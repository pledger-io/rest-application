package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.adapter.api.TransactionProvider;
import com.jongsoft.finance.banking.domain.commands.CreateTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.LinkTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.RegisterSynonymCommand;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.banking.domain.model.EntityRef;
import com.jongsoft.finance.banking.domain.model.TransactionCreationHandler;
import com.jongsoft.finance.banking.types.FailureCode;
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

    private static final Logger log = LoggerFactory.getLogger(ImportProcess.class);

    private ImportContext importContext;

    private final AccountProvider accounts;
    private final BatchImport batchImport;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    private final TransactionProvider transactionProvider;

    public ImportProcess(
            AccountProvider accounts,
            BatchImport batchImport,
            StorageService storageService,
            ObjectMapper objectMapper,
            TransactionProvider transactionProvider) {
        this.accounts = accounts;
        this.batchImport = batchImport;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.transactionProvider = transactionProvider;
    }

    private ImportContext readContext() throws IOException {
        if (importContext != null) {
            return importContext;
        }

        String path = batchImport.getSlug() + "/context.json";
        if (Files.notExists(storageService.getUploadPath().resolve(path))) {
            return null;
        }
        importContext = Objects.requireNonNull(
                objectMapper.readValue(storageService.read(path).get(), ImportContext.class));
        return importContext;
    }

    public ImportSummary summarize() {
        boolean finished = batchImport.getFinished() != null;
        if (finished) {
            return new ImportSummary(Status.COMPLETED, null);
        }

        try {
            return Control.Option(readContext())
                    .map(ImportContext::summarize)
                    .getOrSupply(() -> new ImportSummary(Status.SETUP, null));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read summary for import {}", batchImport.getId());
            return new ImportSummary(Status.FAILED, null);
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

    /// Only persisted review jobs participate. Never start a new import from a notification.
    public boolean recheckMappings(String changedName) throws IOException {
        readContext();
        if (importContext == null
                || !importContext.isStaged()
                || importContext.getCurrentStage() != ProcessingStage.MISSING_ACCOUNT) {
            return false;
        }

        var names = importContext.pendingSynonyms(changedName);
        if (names.isEmpty()) {
            return false;
        }
        var synonyms = accounts.lookupSynonyms(names);
        if (synonyms.isEmpty()) {
            return false;
        }
        return importContext.recheck(new Counterparties(readSnapshot().transactions()), synonyms);
    }

    private void rememberMapping(String taskId, AccountMapping mapping) throws IOException {
        if (!importContext.canReuseSynonym(taskId) || !importContext.isStaged()) {
            return;
        }
        var group = new Counterparties(readSnapshot().transactions()).group(taskId);
        if (group == null || group.ambiguous()) {
            throw StatusException.badRequest("Mapping task has changed.");
        }
        var existing = accounts.lookupSynonyms(List.of(mapping.name())).get(mapping.name());
        if (existing != null) {
            if (group.matches(existing)
                    && !mapping.accountId().equals(existing.account().getId())) {
                throw StatusException.badRequest("Mapping already resolved.");
            }
            return;
        }
        var selected = accounts.lookup(mapping.accountId()).get();
        if (!group.conflictsWith(selected.getIban())) {
            RegisterSynonymCommand.fromImport(mapping.accountId(), mapping.name(), group.iban());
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
            if (!Objects.equals(currency, snapshot.currency())) {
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
                relevantProvider.transactionsProcessed();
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
        if (importConfig instanceof ImportPreferences preferences) {
            var target = accounts.lookup(preferences.accountId())
                    .getOrThrow(() -> StatusException.badRequest("Unknown import account."));
            if (!target.isManaged() || target.isRemove()) {
                throw StatusException.badRequest("Invalid import account.");
            }
            importContext.setConfiguration(preferences.configuration());
            importContext.setCurrentStage(ProcessingStage.ACCOUNT_MAPPING);
        } else {
            importContext.setConfiguration(
                    new ProcessConfiguration(importConfig, null, false, false));
            importContext.waitForUser();
        }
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
                StandardCopyOption.ATOMIC_MOVE,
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
            return reviewTasks(accountNameFor).stream()
                    .map(AccountReview.PendingTask::asUserTask)
                    .toList();
        }

        throw StatusException.notFound("No tasks available");
    }

    private boolean awaitingReview() throws IOException {
        return batchImport.getFinished() == null
                && readContext() != null
                && isWaiting()
                && importContext.getCurrentStage() == ProcessingStage.MISSING_ACCOUNT;
    }

    private void prepareMappings() throws IOException {
        if (!importContext.isGroupedByIdentifier() && importContext.isStaged()) {
            importContext.splitLegacyMappings(new Counterparties(readSnapshot().transactions()));
        }
    }

    public AccountMapping pendingMapping(String taskId, Long accountId) throws IOException {
        if (awaitingReview()) {
            prepareMappings();
            if (importContext.isPendingMapping(taskId)) {
                return new AccountMapping(importContext.mappingName(taskId), accountId);
            }
        }
        throw StatusException.conflict("Mapping task is no longer pending.");
    }

    public List<AccountReview.PendingTask> reviewTasks(Function<Long, String> accountNameFor)
            throws IOException {
        if (!awaitingReview()) {
            return List.of();
        }
        String slug = batchImport.getSlug();
        if (!importContext.isStaged()) {
            return importContext.getAccountMapping().keySet().stream()
                    .filter(importContext::isPendingMapping)
                    .sorted()
                    .map(name -> new AccountReview.PendingTask(
                            new AccountReview.Reference(slug, name),
                            name,
                            null,
                            false,
                            new UserTask.Review(
                                    null,
                                    importContext.getTransactionCounts().get(name),
                                    List.of())))
                    .toList();
        }

        var target = importContext.getConfiguration().accountId();
        var targetName = accountNameFor.apply(target);
        var snapshot = readSnapshot();
        var counterparties = new Counterparties(snapshot.transactions());
        importContext.splitLegacyMappings(counterparties);
        List<AccountReview.PendingTask> tasks = new ArrayList<>();
        for (var group : counterparties.groups()) {
            if (!importContext.isPendingMapping(group.id())) {
                continue;
            }
            var examples = group.rows().stream()
                    .limit(UserTask.Review.EXAMPLE_LIMIT)
                    .map(row -> new UserTask.Example(
                            row.transactionDate(),
                            row.amount(),
                            snapshot.currency(),
                            row.previewDescription(),
                            target,
                            targetName))
                    .toList();
            tasks.add(new AccountReview.PendingTask(
                    new AccountReview.Reference(slug, group.id()),
                    group.name(),
                    group.iban(),
                    importContext.canReuseSynonym(group.id()),
                    new UserTask.Review(group.maskedIdentifier(), group.rows().size(), examples)));
        }
        return tasks;
    }

    public void completeTask(String taskId, ProcessVariable userData) throws IOException {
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

                prepareMappings();
                if (!importContext.isPendingMapping(taskId)
                        || !Objects.equals(importContext.mappingName(taskId), name)) {
                    throw StatusException.badRequest("Unknown or resolved mapping task.");
                }
                rememberMapping(taskId, new AccountMapping(name, accountId));
                importContext.resolveMapping(taskId, accountId);
            } else {
                throw StatusException.badRequest("Missing account mapping.");
            }
        }
    }

    private ProcessingStage processAccountMapping(TransactionSnapshot snapshot) {
        var groups = new Counterparties(snapshot.transactions()).groups();
        var synonyms = accounts.lookupSynonyms(
                groups.stream().map(Counterparties.Group::name).distinct().toList());
        boolean generateAccounts =
                importContext.getConfiguration().generateAccounts() && snapshot.hasKnownCurrency();
        for (var group : groups) {
            if (group.ambiguous()) {
                importContext.recordGroup(group, null, true);
                continue;
            }

            var synonym = synonyms.get(group.name());
            if (synonym != null) {
                boolean compatible = group.matches(synonym);
                importContext.recordGroup(
                        group, compatible ? synonym.account().getId() : null, !compatible);
                continue;
            }

            Account candidate = accounts.lookup(group.name()).getOrSupply(() -> null);
            if (candidate == null && generateAccounts) {
                var type = group.accountType();
                if (type.isPresent()) {
                    Account.create(null, group.name(), snapshot.currency(), type.get());
                    candidate = accounts.lookup(group.name()).getOrSupply(() -> null);
                }
            }

            boolean conflict = candidate != null && group.conflictsWith(candidate.getIban());
            Long accountId = candidate == null || conflict ? null : candidate.getId();
            importContext.recordGroup(group, accountId, conflict);
        }
        if (importContext.getAccountMapping().isEmpty()) {
            if (importContext.getConfiguration().importerConfiguration()
                    instanceof ImportPreferences) {
                batchImport.finish(new Date());
                return ProcessingStage.COMPLETED;
            }
            log.debug("No transactions found, re-starting configuration process.");
            importContext.waitForUser();
            return ProcessingStage.CONFIGURATION;
        }

        if (importContext.hasMissingAccounts()) {
            importContext.waitForUser();
            return ProcessingStage.MISSING_ACCOUNT;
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

            boolean noSimilarTransactions = transactionProvider
                    .similar(
                            new EntityRef(importContext.getConfiguration().accountId()),
                            new EntityRef(accountId),
                            transaction.amount().doubleValue(),
                            transaction.transactionDate())
                    .isEmpty();

            var transactionId =
                    transactionCreationHandler.handleCreatedEvent(new CreateTransactionCommand(
                            transaction.transactionDate(),
                            transaction.description(),
                            transaction.type(),
                            noSimilarTransactions ? null : FailureCode.POSSIBLE_DUPLICATE,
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
