package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

import java.util.UUID;

public record BankDataStaged(UUID collectionId, long bankLinkId, byte[] payload)
        implements ApplicationEvent {

    public static void bankDataStaged(UUID collectionId, long bankLinkId, byte[] payload) {
        new BankDataStaged(collectionId, bankLinkId, payload).publish();
    }
}
