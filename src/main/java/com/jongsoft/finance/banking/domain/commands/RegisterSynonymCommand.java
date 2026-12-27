package com.jongsoft.finance.banking.domain.commands;

import com.jongsoft.finance.ApplicationEvent;

public record RegisterSynonymCommand(long accountId, String synonym, String sourceIban)
        implements ApplicationEvent {

    public static void synonymRegistered(long accountId, String synonym) {
        new RegisterSynonymCommand(accountId, synonym, null).publish();
    }

    public static void fromImport(long accountId, String synonym, String sourceIban) {
        new RegisterSynonymCommand(accountId, synonym, sourceIban).publish();
    }
}
