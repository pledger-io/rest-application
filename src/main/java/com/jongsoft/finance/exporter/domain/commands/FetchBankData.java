package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

public record FetchBankData(long connectionId) implements ApplicationEvent {

    public static void fetchBankData(long connectionId) {
        new FetchBankData(connectionId).publish();
    }
}
