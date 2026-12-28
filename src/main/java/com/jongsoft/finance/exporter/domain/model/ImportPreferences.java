package com.jongsoft.finance.exporter.domain.model;

import io.micronaut.serde.annotation.Serdeable;

@Serdeable
public record ImportPreferences(long accountId, boolean applyRules, boolean generateAccounts)
        implements ImporterConfiguration {

    public ImportPreferences {
        if (accountId <= 0) throw new IllegalArgumentException("Missing target account.");
    }

    public ProcessConfiguration configuration() {
        return new ProcessConfiguration(this, accountId, applyRules, generateAccounts);
    }
}
