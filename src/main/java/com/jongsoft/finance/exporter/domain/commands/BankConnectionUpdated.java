package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;
import com.jongsoft.finance.exporter.types.BankConnectionState;

import java.time.Instant;
import java.util.UUID;

public record BankConnectionUpdated(
        UUID credentialRef, BankConnectionState accessState, Instant expiresAt, long generation)
        implements ApplicationEvent {

    public static void bankConnectionUpdated(
            UUID credentialRef,
            BankConnectionState accessState,
            Instant expiresAt,
            long generation) {
        new BankConnectionUpdated(credentialRef, accessState, expiresAt, generation).publish();
    }
}
