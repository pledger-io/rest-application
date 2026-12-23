package com.jongsoft.finance.exporter.domain.model;

public record ImportSummary(
        Status status, Long targetAccountId, int pendingDecisions, Integer affectedTransactions) {
    public enum Status {
        SETUP,
        QUEUED,
        IMPORTING,
        REVIEW,
        COMPLETED,
        FAILED
    }

    public ImportSummary(Status status, Long targetAccountId) {
        this(status, targetAccountId, 0, 0);
    }
}
