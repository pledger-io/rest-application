package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

public record BankConnectionPurged(long connectionId) implements ApplicationEvent {

    public static void bankConnectionPurged(long connectionId) {
        new BankConnectionPurged(connectionId).publish();
    }
}
