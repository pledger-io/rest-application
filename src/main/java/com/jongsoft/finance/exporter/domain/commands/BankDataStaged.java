package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

public record BankDataStaged(long bankLinkId, byte[] payload) implements ApplicationEvent {

    public static void bankDataStaged(long bankLinkId, byte[] payload) {
        new BankDataStaged(bankLinkId, payload).publish();
    }
}
