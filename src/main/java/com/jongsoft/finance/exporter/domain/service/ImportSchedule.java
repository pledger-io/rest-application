package com.jongsoft.finance.exporter.domain.service;

import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.domain.model.TransactionCreationHandler;
import com.jongsoft.finance.core.adapter.api.UserProvider;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;
import com.jongsoft.finance.core.domain.model.UserAccount;
import com.jongsoft.finance.exporter.adapter.api.ImportProvider;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.service.transaction.ImportProcess;
import com.jongsoft.lang.Control;

import io.micronaut.scheduling.annotation.Scheduled;

import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@Singleton
class ImportSchedule {
    private final Logger log = LoggerFactory.getLogger(ImportSchedule.class);

    private final UserProvider userProvider;
    private final ImportProvider importProvider;
    private final List<ImporterProvider<?>> importerProviders;

    private final AccountProvider accountProvider;
    private final ImportCoordinator coordinator;
    private final TransactionCreationHandler transactionCreationHandler;

    ImportSchedule(
            UserProvider userProvider,
            ImportProvider importProvider,
            List<ImporterProvider<?>> importerProviders,
            AccountProvider accountProvider,
            ImportCoordinator coordinator,
            TransactionCreationHandler transactionCreationHandler) {
        this.userProvider = userProvider;
        this.importProvider = importProvider;
        this.importerProviders = importerProviders;
        this.accountProvider = accountProvider;
        this.coordinator = coordinator;
        this.transactionCreationHandler = transactionCreationHandler;
    }

    @Scheduled(fixedRate = "${application.schedules.exporter.import.rate}", scheduler = "importer")
    void execute() {
        for (UserAccount userAccount : userProvider.lookup()) {
            MDC.put("correlationId", UUID.randomUUID().toString());
            InternalAuthenticationEvent.authenticate(userAccount.getUsername().email());
            coordinator.forCurrentOwner(this::runImportForUser);
        }
    }

    private void runImportForUser() {
        importProvider.lookup().filter(b -> b.getFinished() == null).forEach(this::processImport);
    }

    void processImport(BatchImport batchImport) {
        ImportProcess process = coordinator.processFor(batchImport);

        try {
            processNextStep(process);
        } catch (IOException | RuntimeException e) {
            log.warn(
                    "Failed to process import {} ({})",
                    batchImport.getId(),
                    e.getClass().getSimpleName(),
                    e);
            if (!process.markFailed()) {
                return;
            }
        }

        if (Control.Try(process::saveContext).isFailure()) {
            log.warn("Failed to save context for import {}", batchImport.getId());
        } else if (batchImport.getFinished() != null) {
            Control.Try(process::cleanupSnapshot).recover(e -> {
                log.warn("Failed to remove snapshot for import {}", batchImport.getId());
                return null;
            });
        }
    }

    private void processNextStep(ImportProcess process) throws IOException {
        boolean contextInitialized = !process.loadContext(importerProviders);
        if (contextInitialized) {
            if (process.isWaiting()) {
                coordinator.recheck(process, null);
                return;
            }
            if (process.isFailed()) {
                return;
            }

            process.process(
                    importerProviders,
                    accountId -> accountProvider.lookup(accountId).get().getCurrency(),
                    transactionCreationHandler);
        }
    }
}
