package com.jongsoft.finance.exporter.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

import java.time.LocalDate;

public record BankLinkUpdate(long id, LocalDate lastCollected) implements ApplicationEvent {

    public static void bankLinkUpdate(long id, LocalDate lastCollected) {
        new BankLinkUpdate(id, lastCollected).publish();
    }
}
