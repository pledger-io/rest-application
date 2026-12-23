package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.ImportSummary.Status;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
import com.jongsoft.finance.exporter.types.ProcessingStage;

import io.micronaut.serde.annotation.Serdeable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Serdeable
class ImportContext {
    private ProcessConfiguration configuration;
    private Map<String, Long> accountMapping;
    private Map<String, Integer> transactionCounts = new HashMap<>();
    private ProcessingStage currentStage;
    private boolean pendingUserAction;
    private boolean staged;

    public boolean isStaged() {
        return staged;
    }

    public void setStaged(boolean staged) {
        this.staged = staged;
    }

    public ImportContext() {
        accountMapping = new HashMap<>();
        currentStage = ProcessingStage.CONFIGURATION;
    }

    public ProcessConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(ProcessConfiguration configuration) {
        this.configuration = configuration;
    }

    public Map<String, Long> getAccountMapping() {
        return accountMapping;
    }

    public void setAccountMapping(Map<String, Long> accountMapping) {
        this.accountMapping = accountMapping;
    }

    public Map<String, Integer> getTransactionCounts() {
        return transactionCounts;
    }

    void recordTransaction(String name, Long accountId) {
        transactionCounts.merge(name, 1, Integer::sum);
        addMapping(name, accountId);
    }

    ImportSummary summarize(boolean finished) {
        Long target = configuration == null ? null : configuration.accountId();
        if (finished) {
            return new ImportSummary(Status.COMPLETED, target);
        }
        return switch (currentStage) {
            case CONFIGURATION -> new ImportSummary(Status.SETUP, target);
            case ACCOUNT_MAPPING -> new ImportSummary(Status.QUEUED, target);
            case IMPORTING -> new ImportSummary(Status.IMPORTING, target);
            case COMPLETED -> new ImportSummary(Status.COMPLETED, target);
            case FAILED -> new ImportSummary(Status.FAILED, target);
            case MISSING_ACCOUNT -> reviewSummary(target);
        };
    }

    private ImportSummary reviewSummary(Long target) {
        int decisions = 0;
        Integer affected = 0;
        for (var entry : accountMapping.entrySet()) {
            if (entry.getValue() == null) {
                decisions++;
                // Legacy contexts only stored one mapping per name, without row counts.
                Integer count = transactionCounts.get(entry.getKey());
                affected = count == null || affected == null ? null : affected + count;
            }
        }
        return new ImportSummary(Status.REVIEW, target, decisions, affected);
    }

    public ProcessingStage getCurrentStage() {
        return currentStage;
    }

    public void setCurrentStage(ProcessingStage currentStage) {
        this.currentStage = currentStage;
    }

    public void waitForUser() {
        pendingUserAction = true;
    }

    public boolean isPendingUserAction() {
        return pendingUserAction;
    }

    public void addMapping(String accountName, Long accountId) {
        accountMapping.put(accountName, accountId);
    }

    public boolean hasMissingAccounts() {
        return accountMapping.values().stream().anyMatch(Objects::isNull);
    }

    public long locateAccount(String accountName) {
        return accountMapping.get(accountName);
    }

    public void userReplied() {
        pendingUserAction = false;
    }
}
