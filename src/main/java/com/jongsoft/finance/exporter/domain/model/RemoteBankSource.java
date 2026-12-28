package com.jongsoft.finance.exporter.domain.model;

import java.util.Objects;
import java.util.UUID;

public record RemoteBankSource(UUID id, String maskedNumber, String currency) {
    public RemoteBankSource {
        Objects.requireNonNull(id);
        if (!maskedNumber.matches("••••[A-Za-z0-9]{0,4}") || !currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Invalid bank account details.");
        }
    }
}
