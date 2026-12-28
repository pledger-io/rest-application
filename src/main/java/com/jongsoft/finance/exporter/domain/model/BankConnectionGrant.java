package com.jongsoft.finance.exporter.domain.model;

import com.jongsoft.finance.StatusException;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record BankConnectionGrant(
        String owner, UUID credentialRef, Instant expiresAt, List<RemoteBankSource> accounts) {
    public BankConnectionGrant {
        Objects.requireNonNull(owner);
        Objects.requireNonNull(credentialRef);
        accounts = List.copyOf(accounts);
        if (accounts.stream().map(RemoteBankSource::id).distinct().count() != accounts.size()) {
            throw new IllegalArgumentException("Ambiguous bank account identity.");
        }
    }

    public BankConnectionGrant forOwner(String username) {
        if (!owner.equals(username)) throw StatusException.forbidden("Invalid bank access.");
        return this;
    }

    public RemoteBankSource source(String id) {
        return accounts.stream()
                .filter(source -> source.id().equals(id))
                .findFirst()
                .orElseThrow(() -> StatusException.badRequest("Unknown bank account."));
    }
}
