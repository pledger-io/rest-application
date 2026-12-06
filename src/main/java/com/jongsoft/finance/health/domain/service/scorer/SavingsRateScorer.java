package com.jongsoft.finance.health.domain.service.scorer;

import com.jongsoft.finance.health.domain.commands.HealthComponentComputed.ComponentType;
import com.jongsoft.finance.health.domain.model.HealthComponent;
import com.jongsoft.finance.health.domain.model.HealthScoringModelV1;
import com.jongsoft.finance.health.domain.service.HealthTransactions;
import com.jongsoft.finance.health.types.UnavailableReason;

import jakarta.inject.Singleton;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Map;

@Singleton
class SavingsRateScorer implements HealthComponentScorer {
    private final HealthTransactions transactions;

    SavingsRateScorer(HealthTransactions transactions) {
        this.transactions = transactions;
    }

    @Override
    public ComponentType type() {
        return ComponentType.SAVINGS;
    }

    @Override
    public HealthComponent score(Window window, BigDecimal income) {
        if (income.signum() == 0) {
            return HealthComponent.unavailable(UnavailableReason.NO_INCOME);
        }
        BigDecimal expenses = transactions.total(transactions.filter(window, false));
        double rate =
                income.subtract(expenses).divide(income, MathContext.DECIMAL128).doubleValue();
        return HealthComponent.available(
                rate,
                HealthScoringModelV1.savingsScore(rate),
                Map.of("income", income.doubleValue(), "expenses", expenses.doubleValue()));
    }
}
