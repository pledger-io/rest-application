package com.jongsoft.finance.exporter.adapter.api;

import com.jongsoft.finance.core.domain.ResultPage;
import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.lang.collection.tuple.Pair;
import com.jongsoft.lang.control.Optional;

import java.util.List;
import java.util.UUID;

public interface BankConnectionProvider {
    List<BankConnection> lookup();

    Optional<BankConnection> lookup(UUID id);

    Optional<BankConnection> lookup(Long id);

    ResultPage<Pair<Long, byte[]>> findStagedTransactions(
            long linkedBankAccountId, int skip, int limit);
}
