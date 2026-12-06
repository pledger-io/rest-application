package com.jongsoft.finance.health.domain.service.scorer;

import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.types.SystemAccountTypes;
import com.jongsoft.finance.health.domain.commands.HealthComponentComputed.ComponentType;
import com.jongsoft.finance.health.domain.model.HealthComponent;
import com.jongsoft.finance.health.domain.model.HealthScoringModelV1;
import com.jongsoft.finance.health.domain.service.HealthTransactions;
import com.jongsoft.finance.health.types.UnavailableReason;
import com.jongsoft.lang.Collections;
import com.jongsoft.lang.collection.Sequence;

import jakarta.inject.Singleton;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Map;

@Singleton
class DebtToIncomeScorer implements HealthComponentScorer {
    private static final Sequence<String> LIABILITY_TYPES = Collections.List(
            SystemAccountTypes.LOAN.label(),
            SystemAccountTypes.DEBT.label(),
            SystemAccountTypes.MORTGAGE.label());

    private final HealthTransactions transactions;
    private final AccountProvider accounts;

    DebtToIncomeScorer(HealthTransactions transactions, AccountProvider accounts) {
        this.transactions = transactions;
        this.accounts = accounts;
    }

    @Override
    public ComponentType type() {
        return ComponentType.DEBT;
    }

    @Override
    public HealthComponent score(Window window, BigDecimal income) {
        BigDecimal payments = transactions.total(
                transactions.filter(window, false).counterAccountTypes(LIABILITY_TYPES));
        if (income.signum() == 0 && (payments.signum() != 0 || hasLiabilities(window))) {
            return HealthComponent.unavailable(UnavailableReason.NO_INCOME);
        }

        double ratio = income.signum() == 0
                ? 0
                : payments.divide(income, MathContext.DECIMAL128).doubleValue();
        return HealthComponent.available(
                ratio,
                HealthScoringModelV1.debtScore(ratio),
                Map.of("income", income.doubleValue(), "debtPayments", payments.doubleValue()));
    }

    private boolean hasLiabilities(Window window) {
        return accounts.lookup().stream()
                .anyMatch(account -> LIABILITY_TYPES.toJava().contains(account.getType())
                        && window.currency().getCurrencyCode().equals(account.getCurrency()));
    }
}
