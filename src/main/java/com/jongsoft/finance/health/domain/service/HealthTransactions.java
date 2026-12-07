package com.jongsoft.finance.health.domain.service;

import com.jongsoft.finance.banking.adapter.api.TransactionProvider;
import com.jongsoft.finance.banking.adapter.api.TransactionProvider.FilterCommand;
import com.jongsoft.finance.core.domain.FilterProvider;
import com.jongsoft.finance.health.domain.service.scorer.HealthComponentScorer.Window;
import com.jongsoft.lang.Dates;

import jakarta.inject.Singleton;

import java.math.BigDecimal;

@Singleton
public class HealthTransactions {
    private final TransactionProvider transactions;
    private final FilterProvider<FilterCommand> filters;

    HealthTransactions(TransactionProvider transactions, FilterProvider<FilterCommand> filters) {
        this.transactions = transactions;
        this.filters = filters;
    }

    public FilterCommand filter(Window window, boolean income) {
        return filters.create()
                .ownAccounts()
                .onlyIncome(income)
                .currency(window.currency().getCurrencyCode())
                .range(Dates.range(
                        window.start().atDay(1), window.endExclusive().atDay(1)));
    }

    public BigDecimal total(FilterCommand filter) {
        return transactions.balance(filter).getOrSupply(() -> BigDecimal.ZERO).abs();
    }
}
