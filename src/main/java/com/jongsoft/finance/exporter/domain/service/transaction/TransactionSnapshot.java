package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.service.ImporterProvider;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;

import io.micronaut.serde.ObjectMapper;
import io.micronaut.serde.annotation.Serdeable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

@Serdeable
record TransactionSnapshot(
        int version,
        String batch,
        String source,
        long accountId,
        String currency,
        List<TransactionDTO> transactions) {
    private static final int VERSION = 1;

    TransactionSnapshot {
        transactions = List.copyOf(transactions);
    }

    private static String path(BatchImport batch) {
        return batch.getSlug() + "/transactions.json";
    }

    static TransactionSnapshot load(
            StorageService storage,
            ObjectMapper mapper,
            BatchImport batch,
            ImportContext context,
            ImporterProvider<?> provider,
            String currency)
            throws IOException {
        var config = context.getConfiguration();
        var target = storage.getUploadPath().resolve(path(batch));
        // A crash can publish the snapshot before the new context is saved.
        // Legacy imports waiting for review have no snapshot and need one initial read.
        if (!context.isStaged() && Files.notExists(target)) {
            var rows = new ArrayList<TransactionDTO>();
            provider.readTransactions(rows::add, config.importerConfiguration(), batch);
            var snapshot = new TransactionSnapshot(
                    VERSION,
                    batch.getSlug(),
                    provider.getImporterType(),
                    config.accountId(),
                    currency,
                    rows);
            if (rows.isEmpty()) {
                return snapshot;
            }
            String token = storage.store(mapper.writeValueAsBytes(snapshot));
            if (token == null) {
                throw new IOException("Cannot store transaction snapshot");
            }
            try {
                Files.move(
                        storage.getUploadPath().resolve(token),
                        target,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                storage.remove(token);
                throw e;
            }
        }
        var snapshot = read(storage, mapper, batch, config.accountId());
        if (!currency.equals(snapshot.currency())) {
            throw new IOException("Target currency changed after staging");
        }
        context.setStaged(true);
        return snapshot;
    }

    static TransactionSnapshot read(
            StorageService storage, ObjectMapper mapper, BatchImport batch, long accountId)
            throws IOException {
        var snapshot = mapper.readValue(storage.read(path(batch)).get(), TransactionSnapshot.class);
        if (snapshot.version() != VERSION
                || !batch.getSlug().equals(snapshot.batch())
                || !batch.getConfig().getType().equals(snapshot.source())
                || accountId != snapshot.accountId()
                || snapshot.transactions().isEmpty()) {
            throw new IOException("Incompatible transaction snapshot");
        }
        return snapshot;
    }

    static void cleanup(StorageService storage, BatchImport batch) {
        if (batch.getFinished() != null) {
            storage.remove(path(batch));
        }
    }
}
