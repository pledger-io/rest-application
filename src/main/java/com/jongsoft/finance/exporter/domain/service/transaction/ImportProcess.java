package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.domain.commands.CreateTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.LinkTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.RegisterSynonymCommand;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.banking.domain.model.TransactionCreationHandler;
import com.jongsoft.finance.banking.types.TransactionLinkType;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.core.domain.model.ProcessVariable;
import com.jongsoft.finance.exporter.domain.model.*;
import com.jongsoft.finance.exporter.domain.model.ImportSummary.Status;
import com.jongsoft.finance.exporter.domain.service.ImporterProvider;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.finance.exporter.types.ProcessingStage;
import com.jongsoft.finance.suggestion.domain.commands.ApplyTransactionRulesCommand;
import com.jongsoft.lang.Control;

import io.micronaut.serde.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

public class ImportProcess {

    @FunctionalInterface
    public interface AccountResolver extends Function<String, Account> {}

    private static final Logger log = LoggerFactory.getLogger(ImportProcess.class);

    private ImportContext importContext;

    private final AccountResolver accountResolver;
    private final BatchImport batchImport;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    public ImportProcess(
            AccountResolver accountResolver,
            BatchImport batchImport,
            StorageService storageService,
            ObjectMapper objectMapper) {
        this.accountResolver = accountResolver;
        this.batchImport = batchImport;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
    }

    private ImportContext readContext() throws IOException {
        String path = batchImport.getSlug() + "/context.json";
        if (Files.notExists(storageService.getUploadPath().resolve(path))) {
            return null;
        }
        return Objects.requireNonNull(
                objectMapper.readValue(storageService.read(path).get(), ImportContext.class));
    }

    public ImportSummary summarize() {
        boolean finished = batchImport.getFinished() != null;
        try {
            return Control.Option(readContext())
                    .map(context -> context.summarize(finished))
                    .getOrSupply(() ->
                            new ImportSummary(finished ? Status.COMPLETED : Status.SETUP, null));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read summary for import {}", batchImport.getId());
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

    private ImporterProvider<?> providerFor(List<ImporterProvider<?>> importProviders) {
        return importProviders.stream()
                .filter(provider -> provider.getImporterType()
                        .equals(batchImport.getConfig().getType()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No importer found for format: "
                        + batchImport.getConfig().getType()));
    }

    private TransactionSnapshot readSnapshot() throws IOException {
        var snapshot = objectMapper.readValue(
                storageService
                        .read(TransactionSnapshot.path(batchImport))
                        .getOrThrow(() -> new IOException("Missing transaction snapshot")),
                TransactionSnapshot.class);

        if (!snapshot.isValidFor(batchImport, importContext.getConfiguration().accountId())) {
            throw new IOException("Incompatible transaction snapshot");
        }

        return snapshot;
    }

    public List<TransactionDTO> preview(String taskId, int limit) throws IOException {
        return new Counterparties(readSnapshot().transactions())
                .groups().stream()
                        .filter(group -> group.id().equals(taskId))
                        .flatMap(group -> group.rows().stream())
                        .limit(limit)
                        .toList();
    }

    public void prepareMappingSubmission() throws IOException {
        if (!importContext.isGroupedByIdentifier()
                && importContext.isStaged()
                && importContext.getCurrentStage() == ProcessingStage.MISSING_ACCOUNT) {
            importContext.splitLegacyMappings(new Counterparties(readSnapshot().transactions()));
        }
    }

    public void process(
            List<ImporterProvider<?>> importProviders,
            Function<Long, String> locateCurrency,
            TransactionCreationHandler transactionCreationHandler)
            throws IOException {
        var relevantProvider = providerFor(importProviders);
        var stage = importContext.getCurrentStage();
        if (stage != ProcessingStage.ACCOUNT_MAPPING && stage != ProcessingStage.IMPORTING) {
            return;
        }

        long accountId = importContext.getConfiguration().accountId();
        String currency = locateCurrency.apply(accountId);
        var target = storageService.getUploadPath().resolve(TransactionSnapshot.path(batchImport));
        TransactionSnapshot snapshot;
        if (importContext.isStaged() || !Files.notExists(target)) {
            snapshot = readSnapshot();
            if (!currency.equals(snapshot.currency())) {
                throw new IOException("Target currency changed after staging");
            }
            importContext.setStaged(true);
        } else {
            List<TransactionDTO> rows = new ArrayList<>();
            relevantProvider.readTransactions(
                    rows::add,
                    importContext.getConfiguration().importerConfiguration(),
                    batchImport);
            snapshot = new TransactionSnapshot(
                    TransactionSnapshot.VERSION,
                    batchImport.getSlug(),
                    relevantProvider.getImporterType(),
                    accountId,
                    currency,
                    rows);
            if (!rows.isEmpty()) {
                try {
                    String token = storageService.store(objectMapper.writeValueAsBytes(snapshot));
                    Files.move(
                            storageService.getUploadPath().resolve(token),
                            target,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException e) {
                    markFailed();
                    throw e;
                }
                importContext.setStaged(true);
            }
        }

        if (stage == ProcessingStage.ACCOUNT_MAPPING) {
            importContext.setCurrentStage(processAccountMapping(snapshot));
        } else {
            importContext.setCurrentStage(processImporting(snapshot, transactionCreationHandler));
        }
    }

    /** Returns true when the initial setup context still needs to be saved. */
    public boolean loadContext(List<ImporterProvider<?>> importProviders) throws IOException {
        importContext = readContext();
        if (importContext != null) {
            return false;
        }
        importContext = new ImportContext();
        var relevantProvider = providerFor(importProviders);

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

    public List<UserTask> computeUserTasks(Function<Long, String> accountNameFor)
            throws IOException {
        ProcessingStage currentStage = importContext.getCurrentStage();

        if (currentStage == ProcessingStage.CONFIGURATION) {
            return List.of(new UserTask(
                    "configuration", "configuration", importContext.getConfiguration()));
        }

        if (currentStage == ProcessingStage.MISSING_ACCOUNT) {
            List<UserTask> mappingTasks = new ArrayList<>();
            if (importContext.isStaged()) {
                var target = importContext.getConfiguration().accountId();
                var targetName = accountNameFor.apply(target);
                var snapshot = readSnapshot();
                var counterparties = new Counterparties(snapshot.transactions());
                importContext.splitLegacyMappings(counterparties);
                for (var group : counterparties.groups()) {
                    if (!importContext.getAccountMapping().containsKey(group.id())
                            || importContext.getAccountMapping().get(group.id()) != null) {
                        continue;
                    }
                    var examples = group.rows().stream()
                            .limit(3)
                            .map(row -> new UserTask.Example(
                                    row.transactionDate(),
                                    row.amount(),
                                    snapshot.currency(),
                                    row.previewDescription(),
                                    target,
                                    targetName))
                            .toList();
                    mappingTasks.add(new UserTask(
                            group.id(),
                            "account-mapping",
                            new AccountMapping(group.name(), null),
                            new UserTask.Review(
                                    group.maskedIdentifier(), group.rows().size(), examples)));
                }
                return mappingTasks;
            }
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

                var relevantMapping = importContext.getAccountMapping().get(taskId);
                var restrictedName =
                        importContext.getRestrictedNames().getOrDefault(taskId, taskId);
                if (relevantMapping != null || !Objects.equals(restrictedName, name)) {
                    throw StatusException.badRequest("Unknown or resolved mapping task.");
                }
                if (!importContext.getRestrictedNames().containsKey(taskId)) {
                    RegisterSynonymCommand.synonymRegistered(accountId, name);
                }
                importContext.addMapping(taskId, accountId);
                if (!importContext.hasMissingAccounts()) {
                    importContext.userReplied();
                    importContext.setCurrentStage(ProcessingStage.IMPORTING);
                }
            } else {
                throw StatusException.badRequest("Missing account mapping.");
            }
        }
    }

    private ProcessingStage processAccountMapping(TransactionSnapshot snapshot) {
        for (var group : new Counterparties(snapshot.transactions()).groups()) {
            Account candidate = group.ambiguous() ? null : accountResolver.apply(group.name());
            boolean restricted = candidate == null || group.conflictsWith(candidate.getIban());
            importContext.recordGroup(group, restricted ? null : candidate.getId(), restricted);
        }
        if (importContext.getAccountMapping().isEmpty()) {
            log.debug("No transactions found, re-starting configuration process.");
            importContext.waitForUser();
            return ProcessingStage.CONFIGURATION;
        }

        if (importContext.hasMissingAccounts()) {
            log.debug("Missing accounts: {}", importContext.getAccountMapping().size());
            if (importContext.getConfiguration().generateAccounts()) {
                for (var entry : importContext.getAccountMapping().entrySet()) {
                    if (entry.getValue() == null) {
                        continue;
                    }

                    if (!importContext.getRestrictedNames().containsKey(entry.getKey())) {
                        Account.create(null, entry.getKey(), "EUR", "creditor");
                        var created = accountResolver.apply(entry.getKey());
                        if (created != null)
                            importContext.addMapping(entry.getKey(), created.getId());
                    }
                }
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
            TransactionSnapshot snapshot, TransactionCreationHandler transactionCreationHandler) {
        var counterparties = new Counterparties(snapshot.transactions());
        importContext.splitLegacyMappings(counterparties);
        if (importContext.hasMissingAccounts()) {
            importContext.waitForUser();
            return ProcessingStage.MISSING_ACCOUNT;
        }
        Consumer<TransactionDTO> importJob = transaction -> {
            long accountId = importContext.locateAccount(counterparties.taskId(transaction));

            var transactionId =
                    transactionCreationHandler.handleCreatedEvent(new CreateTransactionCommand(
                            transaction.transactionDate(),
                            transaction.description(),
                            transaction.type(),
                            null,
                            snapshot.currency(),
                            importContext.getConfiguration().accountId(),
                            accountId,
                            transaction.amount()));
            LinkTransactionCommand.linkCreated(
                    transactionId, TransactionLinkType.IMPORT, batchImport.getId());
            if (importContext.getConfiguration().applyRules()) {
                ApplyTransactionRulesCommand.applyTransactionRules(transactionId);
            }
        };

        snapshot.transactions().forEach(importJob);

        batchImport.finish(new Date());
        return ProcessingStage.COMPLETED;
    }

    public void cleanupSnapshot() {
        if (importContext.getCurrentStage() == ProcessingStage.COMPLETED) {
            storageService.remove(TransactionSnapshot.path(batchImport));
        }
    }
}
