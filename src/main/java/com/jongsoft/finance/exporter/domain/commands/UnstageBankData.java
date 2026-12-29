package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

public record UnstageBankData(long bankStageId) implements ApplicationEvent {

    public static void unstageData(long bankStageId) {
        new UnstageBankData(bankStageId).publish();
    }
}
