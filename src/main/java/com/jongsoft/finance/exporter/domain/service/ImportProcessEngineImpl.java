package com.jongsoft.finance.exporter.domain.service;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.core.domain.model.ProcessVariable;
import com.jongsoft.finance.exporter.adapter.api.ImportProcesEngine;
import com.jongsoft.finance.exporter.adapter.api.ImportProvider;
import com.jongsoft.finance.exporter.domain.model.AccountMapping;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
import com.jongsoft.finance.exporter.domain.model.UserTask;
import com.jongsoft.finance.exporter.domain.service.transaction.ImportProcess;
import com.jongsoft.lang.Control;

import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.Predicate;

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
    public List<UserTask> getTasksForBatch(String batchSlug) {
        BatchImport batchImport = importProvider
                .lookup(batchSlug)
                .getOrThrow(() ->
                        StatusException.notFound("Batch with slug " + batchSlug + " not found."));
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

    private Account ownedAccount(Long id) {
        if (id == null) throw StatusException.badRequest("Missing account id.");
        return accounts.lookup(id)
                .filter(Predicate.not(Account::isRemove))
                .getOrThrow(() -> StatusException.notFound("Account not found."));
    }

    @Override
    public void completeTask(String batchSlug, String taskId, ProcessVariable userData) {
        coordinator.forCurrentOwner(() -> submit(batchSlug, taskId, userData));
    }

    private void submit(String batchSlug, String taskId, ProcessVariable userData) {
        BatchImport batchImport = importProvider
                .lookup(batchSlug)
                .getOrThrow(() ->
                        StatusException.notFound("Batch with slug " + batchSlug + " not found."));

        ImportProcess process = coordinator.processFor(batchImport);
        Control.Try(() -> process.loadContext(importerProviders)).get();
        if (!process.isWaiting()) {
            throw StatusException.badRequest("Batch is not waiting for user tasks.");
        }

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
