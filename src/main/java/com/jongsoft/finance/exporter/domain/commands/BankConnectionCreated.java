package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record BankConnectionCreated(
        UUID credentialRef, Instant expiresAt, List<ConnectionLink> links)
        implements ApplicationEvent {

    public record ConnectionLink(
            String sourceId,
            String maskedNumber,
            LocalDate startDate,
            long accountId,
            boolean applyRules,
            boolean generateAccounts) {}

    public static void bankConnectionCreated(
            UUID credentialRef, Instant expiresAt, List<ConnectionLink> links) {
        new BankConnectionCreated(credentialRef, expiresAt, links).publish();
    }
}
