package com.jongsoft.finance.exporter.domain.model;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.exporter.domain.commands.BankConnectionCreated;
import com.jongsoft.finance.exporter.domain.commands.BankConnectionUpdated;
import com.jongsoft.finance.exporter.types.BankConnectionState;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/// Only opaque provider identities and masked display values cross the access boundary.
public class BankConnection {

    public record Preferences(long accountId, boolean applyRules, boolean generateAccounts) {}

    public record Progress(Instant checkedAt, LocalDate lastCollected) {}

    public record Link(
            Long id,
            RemoteBankSource source,
            LocalDate startDate,
            Preferences preferences,
            long backlog,
            Progress progress) {
        public Link(
                Long id,
                RemoteBankSource source,
                LocalDate startDate,
                Preferences preferences,
                long backlog) {
            this(id, source, startDate, preferences, backlog, new Progress(null, null));
        }

        public void validate(Account target) {
            if (target.isRemove()
                    || !target.isManaged()
                    || !source.currency().equals(target.getCurrency())) {
                throw StatusException.badRequest(
                        "Select an active managed account in the same currency.");
            }
        }
    }

    private final Long id;
    private final UUID credentialRef;
    private BankConnectionState state;
    private Instant expiresAt;
    private long generation;
    private List<Link> links;

    private BankConnection(UUID credentialRef, Instant expiresAt, List<Link> bankLinks) {
        this.id = null;
        this.credentialRef = credentialRef;
        this.expiresAt = expiresAt;
        this.links = List.copyOf(bankLinks);

        generation = 1;
        state = BankConnectionState.ACTIVE;

        BankConnectionCreated.bankConnectionCreated(
                credentialRef,
                expiresAt,
                links.stream()
                        .map(link -> new BankConnectionCreated.ConnectionLink(
                                link.source().id(),
                                link.source.maskedNumber(),
                                link.startDate(),
                                link.preferences().accountId(),
                                link.preferences().applyRules(),
                                link.preferences().generateAccounts()))
                        .toList());
    }

    public BankConnection(
            Long id,
            UUID credentialRef,
            BankConnectionState state,
            Instant expiresAt,
            long generation,
            List<Link> links) {
        this.id = id;
        this.credentialRef = credentialRef;
        this.state = state;
        this.expiresAt = expiresAt;
        this.generation = generation;
        this.links = links;
    }

    public void renew(Instant expiresAt) {
        this.expiresAt = expiresAt;
        this.state = BankConnectionState.ACTIVE;
        BankConnectionUpdated.bankConnectionUpdated(
                credentialRef, BankConnectionState.ACTIVE, expiresAt, generation + 1);
    }

    public void rotate(Instant expiresAt) {
        this.expiresAt = expiresAt;
        BankConnectionUpdated.bankConnectionUpdated(
                credentialRef, state, expiresAt, generation + 1);
    }

    public void revoke() {
        this.state = BankConnectionState.REVOKED;
        BankConnectionUpdated.bankConnectionUpdated(
                credentialRef, BankConnectionState.REVOKED, null, generation + 1);
    }

    public BankConnectionState status() {
        if (state == BankConnectionState.ACTIVE
                && expiresAt != null
                && !expiresAt.isAfter(Instant.now())) return BankConnectionState.EXPIRED;
        return state;
    }

    public Long getId() {
        return id;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public UUID getCredentialRef() {
        return credentialRef;
    }

    public List<Link> getLinks() {
        return links;
    }

    public static BankConnection create(
            UUID credentialRef, Instant expiresAt, List<Link> bankLinks) {
        return new BankConnection(credentialRef, expiresAt, bankLinks);
    }
}
