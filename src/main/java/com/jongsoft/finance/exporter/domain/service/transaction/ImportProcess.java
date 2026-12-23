package com.jongsoft.finance.exporter.domain.service.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.domain.commands.CreateTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.LinkTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.RegisterSynonymCommand;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.banking.domain.model.TransactionCreationHandler;
import com.jongsoft.finance.banking.types.TransactionLinkType;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.core.domain.model.ProcessVariable;
import com.jongsoft.finance.exporter.domain.model.AccountMapping;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.ImportSummary.Status;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
import com.jongsoft.finance.exporter.domain.model.UserTask;
import com.jongsoft.finance.exporter.domain.service.ImporterProvider;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.finance.exporter.types.ProcessingStage;
import com.jongsoft.finance.suggestion.domain.commands.ApplyTransactionRulesCommand;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

public class ImportProcess {

    private static final Logger log = LoggerFactory.getLogger(ImportProcess.class);

    private ImportContext importContext;

    private final Function<String, Long> accountResolver;
    private final BatchImport batchImport;
    private final StorageService storageService;
    private static final ObjectMapper objectMapper = new JsonMapper();

    public ImportProcess(
            Function<String, Long> accountResolver,
            BatchImport batchImport,
            StorageService storageService) {
        this.accountResolver = accountResolver;
        this.batchImport = batchImport;
        this.storageService = storageService;
    }

    private static ImportContext readContext(BatchImport batch, StorageService storage)
            throws IOException {
        String path = batch.getSlug() + "/context.json";
        if (Files.notExists(storage.getUploadPath().resolve(path))) {
            return null;
        }
        return Objects.requireNonNull(
                objectMapper.readValue(storage.read(path).get(), ImportContext.class));
    }

    public static ImportSummary summarize(BatchImport batch, StorageService storage) {
        boolean finished = batch.getFinished() != null;
        try {
            var context = readContext(batch, storage);
            return context == null
                    ? new ImportSummary(finished ? Status.COMPLETED : Status.SETUP, null)
                    : context.summarize(finished);
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read summary for import {}", batch.getId());
            return new ImportSummary(finished ? Status.COMPLETED : Status.FAILED, null);
        }
    }

    public boolean markFailed() {
        // Never overwrite an existing context that could not be read.
        if (importContext == null) {
            return false;
        }
        importContext.setCurrentStage(ProcessingStage.FAILED);
        importContext.userReplied();
        return true;
    }

    public boolean isFailed() {
        return importContext.getCurrentStage() == ProcessingStage.FAILED;
    }

    public boolean isWaiting() {
        return importContext.isPendingUserAction();
    }

    public void process(
            List<ImporterProvider<?>> importProviders,
            Function<Long, String> locateCurrency,
            TransactionCreationHandler transactionCreationHandler) {
        ImporterProvider<?> relevantProvider = importProviders.stream()
                .filter(provider -> provider.getImporterType()
                        .equals(batchImport.getConfig().getType()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No importer found for format: "
                        + batchImport.getConfig().getType()));

        ProcessingStage nextStage = switch (importContext.getCurrentStage()) {
            case CONFIGURATION, MISSING_ACCOUNT, COMPLETED, FAILED ->
                importContext.getCurrentStage();
            case ACCOUNT_MAPPING -> processAccountMapping(relevantProvider);
            case IMPORTING ->
                processImporting(relevantProvider, locateCurrency, transactionCreationHandler);
        };
        importContext.setCurrentStage(nextStage);
    }

    /** Returns true when the initial setup context still needs to be saved. */
    public boolean loadContext(List<ImporterProvider<?>> importProviders) throws IOException {
        importContext = readContext(batchImport, storageService);
        if (importContext != null) {
            return false;
        }
        importContext = new ImportContext();
        ImporterProvider<?> relevantProvider = importProviders.stream()
                .filter(provider -> provider.getImporterType()
                        .equals(batchImport.getConfig().getType()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No importer found for format: "
                        + batchImport.getConfig().getType()));

        var importConfig = relevantProvider.loadConfiguration(batchImport.getConfig());
        importContext.setConfiguration(new ProcessConfiguration(importConfig, null, false, false));
        importContext.waitForUser();
        return true;
    }

    public void saveContext() throws IOException {
        if (!Files.exists(storageService.getUploadPath().resolve(batchImport.getSlug()))) {
            Files.createDirectories(storageService.getUploadPath().resolve(batchImport.getSlug()));
        }

        String fileCode = storageService.store(objectMapper.writeValueAsBytes(importContext));
        Files.move(
                storageService.getUploadPath().resolve(fileCode),
                storageService.getUploadPath().resolve(batchImport.getSlug() + "/context.json"),
                StandardCopyOption.REPLACE_EXISTING);
    }

    public List<UserTask> computeUserTasks() {
        ProcessingStage currentStage = importContext.getCurrentStage();

        if (currentStage == ProcessingStage.CONFIGURATION) {
            return List.of(new UserTask(
                    "configuration", "configuration", importContext.getConfiguration()));
        }

        if (currentStage == ProcessingStage.MISSING_ACCOUNT) {
            List<UserTask> mappingTasks = new ArrayList<>();
            for (var accountName : importContext.getAccountMapping().keySet()) {
                if (importContext.getAccountMapping().get(accountName) != null) {
                    continue;
                }
                mappingTasks.add(new UserTask(
                        accountName, "account-mapping", new AccountMapping(accountName, null)));
            }
            return mappingTasks;
        }

        throw StatusException.notFound("No tasks available");
    }

    public void completeTask(String taskId, ProcessVariable userData) {
        ProcessingStage currentStage = importContext.getCurrentStage();

        if (currentStage == ProcessingStage.CONFIGURATION) {
            if (userData instanceof ProcessConfiguration configuration) {
                if (configuration.accountId() == null) {
                    throw StatusException.badRequest("Missing account id.");
                }

                importContext.userReplied();
                importContext.setConfiguration(configuration);
                importContext.setCurrentStage(ProcessingStage.ACCOUNT_MAPPING);
            } else {
                throw StatusException.badRequest("Missing configuration.");
            }
        }

        if (currentStage == ProcessingStage.MISSING_ACCOUNT) {
            if (userData instanceof AccountMapping(String name, Long accountId)) {
                if (accountId == null) {
                    throw StatusException.badRequest("Missing account id.");
                }

                RegisterSynonymCommand.synonymRegistered(accountId, name);
                importContext.addMapping(name, accountId);
                if (!importContext.hasMissingAccounts()) {
                    importContext.userReplied();
                    importContext.setCurrentStage(ProcessingStage.IMPORTING);
                }
            } else {
                throw StatusException.badRequest("Missing account mapping.");
            }
        }
    }

    private ProcessingStage processAccountMapping(ImporterProvider<?> relevantProvider) {
        Consumer<TransactionDTO> accountExtractor = transaction -> {
            importContext.recordTransaction(
                    transaction.opposingName(), accountResolver.apply(transaction.opposingName()));
        };

        readTransactions(accountExtractor, relevantProvider);
        if (importContext.getAccountMapping().isEmpty()) {
            log.debug("No transactions found, re-starting configuration process.");
            importContext.waitForUser();
            return ProcessingStage.CONFIGURATION;
        }

        if (importContext.hasMissingAccounts()) {
            log.debug("Missing accounts: {}", importContext.getAccountMapping().size());
            if (importContext.getConfiguration().generateAccounts()) {
                importContext.getAccountMapping().entrySet().stream()
                        .filter(entry -> entry.getValue() == null)
                        .forEach(entry -> {
                            Account.create(null, entry.getKey(), "EUR", "creditor");
                            importContext.addMapping(
                                    entry.getKey(), accountResolver.apply(entry.getKey()));
                        });
            }

            if (importContext.hasMissingAccounts()) {
                importContext.waitForUser();
                return ProcessingStage.MISSING_ACCOUNT;
            }
        }

        log.debug("Account mapping complete, starting import process.");
        return ProcessingStage.IMPORTING;
    }

    private ProcessingStage processImporting(
            ImporterProvider<?> relevantProvider,
            Function<Long, String> locateCurrency,
            TransactionCreationHandler transactionCreationHandler) {
        String currency = locateCurrency.apply(importContext.getConfiguration().accountId());

        Consumer<TransactionDTO> importJob = transaction -> {
            long accountId = importContext.locateAccount(transaction.opposingName());

            var transactionId =
                    transactionCreationHandler.handleCreatedEvent(new CreateTransactionCommand(
                            transaction.transactionDate(),
                            transaction.description(),
                            transaction.type(),
                            null,
                            currency,
                            importContext.getConfiguration().accountId(),
                            accountId,
                            BigDecimal.valueOf(transaction.amount())));
            LinkTransactionCommand.linkCreated(
                    transactionId, TransactionLinkType.IMPORT, batchImport.getId());
            if (importContext.getConfiguration().applyRules()) {
                ApplyTransactionRulesCommand.applyTransactionRules(transactionId);
            }
        };

        readTransactions(importJob, relevantProvider);

        batchImport.finish(new Date());
        return ProcessingStage.COMPLETED;
    }

    private void readTransactions(
            Consumer<TransactionDTO> consumer, ImporterProvider<?> relevantProvider) {
        relevantProvider.readTransactions(
                consumer::accept,
                importContext.getConfiguration().importerConfiguration(),
                batchImport);
    }
}
