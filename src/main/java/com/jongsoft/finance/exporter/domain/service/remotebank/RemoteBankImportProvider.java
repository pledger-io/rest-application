package com.jongsoft.finance.exporter.domain.service.remotebank;

import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.exporter.adapter.api.BankConnectionProvider;
import com.jongsoft.finance.exporter.domain.commands.UnstageBankData;
import com.jongsoft.finance.exporter.domain.model.*;
import com.jongsoft.finance.exporter.domain.service.ImporterProvider;
import com.jongsoft.finance.exporter.domain.service.TransactionConsumer;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.lang.collection.tuple.Pair;

import io.micronaut.serde.ObjectMapper;

import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Singleton
class RemoteBankImportProvider implements ImporterProvider<ImportPreferences> {

    private static final int PAGE_SIZE = 50;

    private final Logger logger = LoggerFactory.getLogger(RemoteBankImportProvider.class);
    private final BankConnectionProvider bankConnectionProvider;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    private final ThreadLocal<List<Long>> stagedEntriesToBeCleared = new ThreadLocal<>();

    RemoteBankImportProvider(
            BankConnectionProvider bankConnectionProvider,
            StorageService storageService,
            ObjectMapper objectMapper) {
        this.bankConnectionProvider = bankConnectionProvider;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void readTransactions(
            TransactionConsumer consumer,
            ImporterConfiguration updatedConfiguration,
            BatchImport importJob) {
        RemoteBankConfiguration config = storageService
                .read(importJob.getConfig().getFileCode())
                .map(this::parseConfiguration)
                .getOrThrow(() -> new IllegalStateException("Configuration not found on disk"));

        int processedRows = 0;
        long totalRows = Long.MAX_VALUE;
        stagedEntriesToBeCleared.set(new ArrayList<>());
        while (processedRows < totalRows) {
            var stagedTransactions = bankConnectionProvider.findStagedTransactions(
                    config.bankLinkId(), processedRows, PAGE_SIZE);
            if (processedRows == 0) {
                totalRows = stagedTransactions.total();
            }
            logger.debug(
                    "Processing page of {} staged transactions for {}.",
                    stagedTransactions.content().size(),
                    config.bankLinkId());

            for (Pair<Long, byte[]> stagedTransaction : stagedTransactions.content()) {
                TransactionDTO transaction = parseTransaction(stagedTransaction.getSecond());
                if (transaction == null) {
                    continue;
                }

                consumer.accept(transaction);
                stagedEntriesToBeCleared.get().add(stagedTransaction.getFirst());
            }
            processedRows += stagedTransactions.content().size();
        }
    }

    @Override
    public ImportPreferences loadConfiguration(BatchImportConfig batchImportConfig) {
        RemoteBankConfiguration config = storageService
                .read(batchImportConfig.getFileCode())
                .map(this::parseConfiguration)
                .getOrThrow(() -> new IllegalStateException("Configuration not found on disk"));

        BankConnection.Link remoteBankLink =
                bankConnectionProvider.lookup(config.bankConnectionId()).stream()
                        .flatMap(connection -> connection.getLinks().stream())
                        .filter(link -> link.id() == config.bankLinkId())
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException(
                                "Could not locate bank connection link for import "
                                        + batchImportConfig.getId()));

        return new ImportPreferences(
                remoteBankLink.preferences().accountId(),
                remoteBankLink.preferences().applyRules(),
                remoteBankLink.preferences().generateAccounts());
    }

    @Override
    public void transactionsProcessed() {
        List<Long> ids = stagedEntriesToBeCleared.get();
        if (ids != null) {
            ids.forEach(UnstageBankData::unstageData);
        }

        stagedEntriesToBeCleared.remove();
    }

    private RemoteBankConfiguration parseConfiguration(byte[] jsonBytes) {
        try {
            return objectMapper.readValue(jsonBytes, RemoteBankConfiguration.class);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to parse remote bank configuration");
        }
    }

    private TransactionDTO parseTransaction(byte[] jsonBytes) {
        try {
            return objectMapper.readValue(jsonBytes, TransactionDTO.class);
        } catch (IOException e) {
            logger.warn("Failed to parse transaction data from staged record.", e);
            return null;
        }
    }
}
