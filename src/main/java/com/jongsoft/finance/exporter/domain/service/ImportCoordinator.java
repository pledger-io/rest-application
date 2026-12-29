package com.jongsoft.finance.exporter.domain.service;

import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.adapter.api.TransactionProvider;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.core.domain.AuthenticationFacade;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.service.transaction.ImportProcess;

import io.micronaut.serde.ObjectMapper;

import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.function.Supplier;
import java.util.stream.Stream;

/// The scheduler and task submissions both replace the same stored contexts.
/// Serialize their read/modify/write cycles per owner, including cross-job decisions.
@Singleton
class ImportCoordinator {
    private static final Logger log = LoggerFactory.getLogger(ImportCoordinator.class);

    private final Object[] locks = Stream.generate(Object::new).limit(256).toArray();
    private final AuthenticationFacade authentication;
    private final AccountProvider accounts;
    private final StorageService storage;
    private final ObjectMapper mapper;
    private final TransactionProvider transactionProvider;

    ImportCoordinator(
            AuthenticationFacade authentication,
            AccountProvider accounts,
            StorageService storage,
            ObjectMapper mapper,
            TransactionProvider transactionProvider) {
        this.authentication = authentication;
        this.accounts = accounts;
        this.storage = storage;
        this.mapper = mapper;
        this.transactionProvider = transactionProvider;
    }

    void forCurrentOwner(Runnable action) {
        forCurrentOwner(() -> {
            action.run();
            return null;
        });
    }

    <T> T forCurrentOwner(Supplier<T> action) {
        int index = Math.floorMod(authentication.authenticated().hashCode(), locks.length);
        synchronized (locks[index]) {
            return action.get();
        }
    }

    ImportProcess processFor(BatchImport batch) {
        return new ImportProcess(accounts, batch, storage, mapper, transactionProvider);
    }

    void recheck(ImportProcess process, String name) {
        try {
            if (process.recheckMappings(name)) {
                process.saveContext();
            }
        } catch (IOException | RuntimeException e) {
            // The committed synonym remains available for the next scheduled check.
            log.warn("Cannot recheck waiting import ({})", e.getClass().getSimpleName());
        }
    }
}
