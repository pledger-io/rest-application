package com.jongsoft.finance.exporter.domain.service;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.core.domain.model.ProcessVariable;
import com.jongsoft.finance.exporter.adapter.api.ImportProcesEngine;
import com.jongsoft.finance.exporter.adapter.api.ImportProvider;
import com.jongsoft.finance.exporter.domain.model.AccountMapping;
import com.jongsoft.finance.exporter.domain.model.AccountReview;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
import com.jongsoft.finance.exporter.domain.model.UserTask;
import com.jongsoft.finance.exporter.domain.service.transaction.ImportProcess;
import com.jongsoft.lang.Control;

import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Singleton
class ImportProcessEngineImpl implements ImportProcesEngine {

    private final AccountProvider accounts;
    private final ImportCoordinator coordinator;
    private final ImportProvider importProvider;
    private final List<ImporterProvider<?>> importerProviders;

    ImportProcessEngineImpl(
            AccountProvider accounts,
            ImportCoordinator coordinator,
            ImportProvider importProvider,
            List<ImporterProvider<?>> importerProviders) {
        this.accounts = accounts;
        this.coordinator = coordinator;
        this.importProvider = importProvider;
        this.importerProviders = importerProviders;
    }

    @Override
    public ImportSummary summarize(BatchImport batch) {
        ImportProcess process = coordinator.processFor(batch);
        return process.summarize();
    }

    @Override
    public AccountReview getAccountReview(String jobSlug) {
        return coordinator.forCurrentOwner(() -> {
            var batches = Control.Option(jobSlug)
                    .map(this::ownedBatch)
                    .map(Stream::of)
                    .getOrSupply(() ->
                            importProvider
                                    .lookup()
                                    .filter(batch -> batch.getFinished() == null)
                                    .stream()
                                    .sorted(Comparator.comparing(BatchImport::getId)));

            List<AccountReview.PendingTask> tasks = batches.map(coordinator::processFor)
                    .flatMap(e -> reviewTasks(e).stream())
                    .toList();
            return AccountReview.combine(tasks);
        });
    }

    @Override
    public void resolveAccountReview(AccountReview.Reference reference, Long accountId) {
        coordinator.forCurrentOwner(() -> {
            var process = coordinator.processFor(ownedBatch(reference.jobSlug()));
            try {
                var mapping = process.pendingMapping(reference.taskId(), accountId);
                saveDecision(process, reference.jobSlug(), reference.taskId(), mapping);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read mapping task", e);
            }
        });
    }

    @Override
    public List<UserTask> getTasksForBatch(String batchSlug) {
        BatchImport batchImport = ownedBatch(batchSlug);
        if (batchImport.getFinished() != null) {
            throw StatusException.gone("Batch is already completed.");
        }

        ImportProcess process = coordinator.processFor(batchImport);
        Control.Try(() -> process.loadContext(importerProviders)).get();
        if (!process.isWaiting()) {
            throw StatusException.badRequest("Batch is not waiting for user tasks.");
        }

        return Control.Try(() -> process.computeUserTasks(id -> ownedAccount(id).getName()))
                .get();
    }

    @Override
    public void completeTask(String batchSlug, String taskId, ProcessVariable userData) {
        coordinator.forCurrentOwner(() -> submit(batchSlug, taskId, userData));
    }

    private Account ownedAccount(Long id) {
        if (id == null) throw StatusException.badRequest("Missing account id.");
        return accounts.lookup(id)
                .filter(Predicate.not(Account::isRemove))
                .getOrThrow(() -> StatusException.notFound("Account not found."));
    }

    private void submit(String batchSlug, String taskId, ProcessVariable userData) {
        BatchImport batchImport = ownedBatch(batchSlug);

        ImportProcess process = coordinator.processFor(batchImport);
        Control.Try(() -> process.loadContext(importerProviders)).get();
        if (!process.isWaiting()) {
            throw StatusException.badRequest("Batch is not waiting for user tasks.");
        }

        saveDecision(process, batchSlug, taskId, userData);
    }

    private List<AccountReview.PendingTask> reviewTasks(ImportProcess process) {
        try {
            return process.reviewTasks(id -> ownedAccount(id).getName());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read account review", e);
        }
    }

    private BatchImport ownedBatch(String slug) {
        return importProvider
                .lookup(slug)
                .getOrThrow(
                        () -> StatusException.notFound("Batch with slug " + slug + " not found."));
    }

    private void saveDecision(
            ImportProcess process, String batchSlug, String taskId, ProcessVariable userData) {
        if (userData instanceof AccountMapping mapping) {
            ownedAccount(mapping.accountId());
        } else if (userData instanceof ProcessConfiguration configuration) {
            ownedAccount(configuration.accountId());
        }
        try {
            process.completeTask(taskId, userData);
            process.saveContext();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot save import decision", e);
        }

        // The synchronous synonym handler has committed before we notify other jobs.
        if (userData instanceof AccountMapping mapping) {
            importProvider
                    .lookup()
                    .filter(batch ->
                            batch.getFinished() == null && !batchSlug.equals(batch.getSlug()))
                    .forEach(batch ->
                            coordinator.recheck(coordinator.processFor(batch), mapping.name()));
        }
    }
}
