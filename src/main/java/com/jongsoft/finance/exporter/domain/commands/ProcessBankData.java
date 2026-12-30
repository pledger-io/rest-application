package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

public record ProcessBankData() implements ApplicationEvent {

    public static void processBankData() {
        new ProcessBankData().publish();
    }
}
