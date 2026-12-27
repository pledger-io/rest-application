package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;

import io.micronaut.serde.annotation.Serdeable;

import java.util.List;

@Serdeable
record TransactionSnapshot(
        int version,
        String batch,
        String source,
        long accountId,
        String currency,
        List<TransactionDTO> transactions) {
    static final int VERSION = 1;

    TransactionSnapshot {
        transactions = List.copyOf(transactions);
    }

    static String path(BatchImport batch) {
        return batch.getSlug() + "/transactions.json";
    }

    boolean isValidFor(BatchImport batch, long accountId) {
        return version() == VERSION
                && batch.getSlug().equals(batch())
                && batch.getConfig().getType().equals(source())
                && accountId == accountId()
                && !transactions().isEmpty();
    }
}
