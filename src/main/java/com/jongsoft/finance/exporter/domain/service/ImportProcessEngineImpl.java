package com.jongsoft.finance.exporter.domain.service;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.core.adapter.api.StorageService;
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

import io.micronaut.serde.ObjectMapper;

import jakarta.inject.Singleton;

import java.util.List;
import java.util.function.Predicate;

@Singleton
class ImportProcessEngineImpl implements ImportProcesEngine {

    private final AccountProvider accounts;
    private final ObjectMapper mapper;
    private final ImportProvider importProvider;
    private final StorageService storageService;
    private final List<ImporterProvider<?>> importerProviders;

    ImportProcessEngineImpl(
            AccountProvider accounts,
            ObjectMapper mapper,
            ImportProvider importProvider,
            StorageService storageService,
            List<ImporterProvider<?>> importerProviders) {
        this.accounts = accounts;
        this.mapper = mapper;
        this.importProvider = importProvider;
        this.storageService = storageService;
        this.importerProviders = importerProviders;
    }

    @Override
    public ImportSummary summarize(BatchImport batch) {
        ImportProcess process = new ImportProcess(_ -> null, batch, storageService, mapper);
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

        ImportProcess process = new ImportProcess(_ -> null, batchImport, storageService, mapper);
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
        BatchImport batchImport = importProvider
                .lookup(batchSlug)
                .getOrThrow(() ->
                        StatusException.notFound("Batch with slug " + batchSlug + " not found."));

        ImportProcess process = new ImportProcess(_ -> null, batchImport, storageService, mapper);
        Control.Try(() -> process.loadContext(importerProviders)).get();
        if (!process.isWaiting()) {
            throw StatusException.badRequest("Batch is not waiting for user tasks.");
        }

        if (userData instanceof AccountMapping mapping) {
            ownedAccount(mapping.accountId());
            Control.Try(process::prepareMappingSubmission).get();
        } else if (userData instanceof ProcessConfiguration configuration) {
            ownedAccount(configuration.accountId());
        }
        process.completeTask(taskId, userData);
        Control.Try(process::saveContext).get();
    }
}
