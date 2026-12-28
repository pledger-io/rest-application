package com.jongsoft.finance.exporter.adapter.api;

import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.lang.control.Optional;

import java.util.List;
import java.util.UUID;

public interface BankConnectionProvider {
    List<BankConnection> lookup();

    Optional<BankConnection> lookup(UUID id);

    Optional<BankConnection> lookup(Long id);
}
