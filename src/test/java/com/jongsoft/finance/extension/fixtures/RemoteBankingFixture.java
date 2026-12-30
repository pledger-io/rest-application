package com.jongsoft.finance.extension.fixtures;

import com.jongsoft.finance.exporter.domain.model.BankConnectionGrant;
import com.jongsoft.finance.exporter.domain.model.RemoteBankSource;

import java.util.List;
import java.util.UUID;

public class RemoteBankingFixture {

    private RemoteBankingFixture() {
    }

    public static BankConnectionGrant createBankConnectionGrant(String owner, String sourceId) {
        return new BankConnectionGrant(
            owner,
            UUID.randomUUID(),
            null,
            List.of(new RemoteBankSource(sourceId, "••••1234","EUR")));
    }
}
