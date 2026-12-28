package com.jongsoft.finance.exporter.adapter.api;

import com.jongsoft.finance.exporter.domain.model.BankConnectionGrant;

import java.util.UUID;

public interface RemoteBankAccess {
    BankConnectionGrant discover(String owner);

    BankConnectionGrant renew(String owner, UUID credentialRef);

    BankConnectionGrant rotate(String owner, UUID credentialRef);

    /// Idempotently revoke where supported and remove the local credentials.
    void disconnect(String owner, UUID credentialRef);
}
