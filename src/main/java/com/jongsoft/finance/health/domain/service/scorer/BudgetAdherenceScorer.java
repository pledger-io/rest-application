package com.jongsoft.finance.health.domain.service.scorer;

import com.jongsoft.finance.budget.adapter.api.BudgetCalculator;
import com.jongsoft.finance.budget.domain.model.ComputedExpense;
import com.jongsoft.finance.health.domain.commands.HealthComponentComputed.ComponentType;
import com.jongsoft.finance.health.domain.model.HealthComponent;
import com.jongsoft.finance.health.domain.model.HealthScoringModelV1;
import com.jongsoft.finance.health.types.UnavailableReason;

import jakarta.inject.Singleton;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@Singleton
class BudgetAdherenceScorer implements HealthComponentScorer {
    private final BudgetCalculator balances;

    BudgetAdherenceScorer(BudgetCalculator balances) {
        this.balances = balances;
    }

    @Override
    public ComponentType type() {
        return ComponentType.BUDGET;
    }

    @Override
    public HealthComponent score(Window window, BigDecimal income) {
        double total = 0;
        int activeMonths = 0;
        for (YearMonth month = window.start();
                month.isBefore(window.endExclusive());
                month = month.plusMonths(1)) {
            var expenses = balances.compute(month, window.currency());
            if (expenses.isPresent()) {
                total += monthlyScore(expenses.get());
                activeMonths++;
            }
        }
        if (activeMonths == 0) {
            return HealthComponent.unavailable(UnavailableReason.NO_BUDGET);
        }
        double mean = total / activeMonths;
        return HealthComponent.available(mean, mean, Map.of());
    }

    private double monthlyScore(List<ComputedExpense> expenses) {
        double spend = 0;
        double weightedScore = 0;
        for (ComputedExpense expense : expenses) {
            double spent = expense.amountSpent().abs().doubleValue();
            double expected = expense.expense().computeBudget();
            if (spent > 0) {
                double usage = expected > 0 ? spent / expected : Double.POSITIVE_INFINITY;
                weightedScore += spent * HealthScoringModelV1.budgetScore(usage);
                spend += spent;
            }
        }
        return spend == 0 ? HealthScoringModelV1.MAX_SCORE : weightedScore / spend;
    }
}
