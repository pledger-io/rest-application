package com.jongsoft.finance.exporter.domain.jpa.entity;

import com.jongsoft.finance.ApplicationEvent;

public record BankConnectionEnded(long id) implements ApplicationEvent {

    public static void bankConnectionEnded(long id) {
        new BankConnectionEnded(id).publish();
    }
}
