package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.banking.domain.model.AccountSynonym;
import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.ImportSummary.Status;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
import com.jongsoft.finance.exporter.types.ProcessingStage;

import io.micronaut.serde.annotation.Serdeable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Serdeable
class ImportContext {
    private ProcessConfiguration configuration;
    private Map<String, Long> accountMapping;
    private Map<String, Integer> transactionCounts = new HashMap<>();
    // Explicit decisions for these tasks must never create a name-wide synonym.
    private Map<String, String> restrictedNames = new HashMap<>();
    private ProcessingStage currentStage;
    private boolean pendingUserAction;
    private boolean staged;
    private boolean groupedByIdentifier;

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

    public void setTransactionCounts(Map<String, Integer> transactionCounts) {
        this.transactionCounts = transactionCounts;
    }

    public Map<String, String> getRestrictedNames() {
        return restrictedNames;
    }

    public void setRestrictedNames(Map<String, String> restrictedNames) {
        this.restrictedNames = restrictedNames;
    }

    public boolean isGroupedByIdentifier() {
        return groupedByIdentifier;
    }

    public void setGroupedByIdentifier(boolean groupedByIdentifier) {
        this.groupedByIdentifier = groupedByIdentifier;
    }

    public boolean isStaged() {
        return staged;
    }

    public void setStaged(boolean staged) {
        this.staged = staged;
    }

    void recordGroup(Counterparties.Group group, Long accountId, boolean restricted) {
        groupedByIdentifier = true;
        transactionCounts.put(group.id(), group.rows().size());
        addMapping(group.id(), accountId);
        if (restricted) {
            restrictedNames.put(group.id(), group.name());
        }
    }

    // A snapshot created before identifier-aware mapping may still have one entry per name.
    void splitLegacyMappings(Counterparties counterparties) {
        if (groupedByIdentifier) return;
        groupedByIdentifier = true;
        for (var group : counterparties.groups()) {
            if (group.ambiguous() && !accountMapping.containsKey(group.id())) {
                accountMapping.remove(group.name());
                transactionCounts.remove(group.name());
                recordGroup(group, null, true);
            }
        }
    }

    ImportSummary summarize() {
        Long target = configuration == null ? null : configuration.accountId();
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

    public void setPendingUserAction(boolean pendingUserAction) {
        this.pendingUserAction = pendingUserAction;
    }

    List<String> pendingSynonyms(String changedName) {
        return accountMapping.keySet().stream()
                .filter(this::canReuseSynonym)
                .filter(name -> changedName == null || changedName.equals(name))
                .toList();
    }

    boolean recheck(Counterparties counterparties, Map<String, AccountSynonym> synonyms) {
        splitLegacyMappings(counterparties);
        boolean changed = false;
        for (var group : counterparties.groups()) {
            var synonym = synonyms.get(group.name());
            if (synonym != null && canReuseSynonym(group.id()) && group.matches(synonym)) {
                resolveMapping(group.id(), synonym.account().getId());
                changed = true;
            }
        }
        return changed;
    }

    boolean canReuseSynonym(String taskId) {
        return isPendingMapping(taskId) && !restrictedNames.containsKey(taskId);
    }

    String mappingName(String taskId) {
        return restrictedNames.getOrDefault(taskId, taskId);
    }

    boolean isPendingMapping(String taskId) {
        return currentStage == ProcessingStage.MISSING_ACCOUNT
                && accountMapping.containsKey(taskId)
                && accountMapping.get(taskId) == null;
    }

    void resolveMapping(String taskId, long accountId) {
        addMapping(taskId, accountId);
        if (!hasMissingAccounts()) {
            userReplied();
            currentStage = ProcessingStage.IMPORTING;
        }
    }

    void addMapping(String accountName, Long accountId) {
        if (accountName != null) {
            accountMapping.put(accountName, accountId);
        }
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
