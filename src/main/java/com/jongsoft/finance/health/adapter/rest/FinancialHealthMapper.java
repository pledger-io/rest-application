package com.jongsoft.finance.health.adapter.rest;

import static com.jongsoft.finance.rest.model.FinancialHealthResponseComponentsInnerType.BUDGET_ADHERENCE;
import static com.jongsoft.finance.rest.model.FinancialHealthResponseComponentsInnerType.DEBT_TO_INCOME;
import static com.jongsoft.finance.rest.model.FinancialHealthResponseComponentsInnerType.SAVINGS_RATE;

import com.jongsoft.finance.health.domain.model.HealthComponent;
import com.jongsoft.finance.health.domain.model.HealthSnapshot;
import com.jongsoft.finance.rest.model.FinancialHealthResponse;
import com.jongsoft.finance.rest.model.FinancialHealthResponseComponentsInner;
import com.jongsoft.finance.rest.model.FinancialHealthResponseComponentsInnerType;
import com.jongsoft.finance.rest.model.FinancialHealthResponseComponentsInnerUnavailableReason;
import com.jongsoft.finance.rest.model.FinancialHealthResponseRating;
import com.jongsoft.finance.rest.model.FinancialHealthResponseStatus;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

final class FinancialHealthMapper {
    private FinancialHealthMapper() {}

    static FinancialHealthResponse toResponse(HealthSnapshot snapshot) {
        var score = snapshot.getHealthScore();
        var rating = score.rating();
        var configuration = snapshot.getConfiguration();

        return new FinancialHealthResponse(
                snapshot.getPeriod().toString(),
                score.score(),
                rating == null ? null : FinancialHealthResponseRating.fromValue(rating.name()),
                FinancialHealthResponseStatus.fromValue(snapshot.getStatus().name()),
                configuration.windowMonths(),
                configuration.algorithmVersion(),
                snapshot.getCurrency().getCurrencyCode(),
                snapshot.getComputedAt()
                        .atZone(ZoneId.systemDefault())
                        .withZoneSameInstant(ZoneOffset.UTC),
                List.of(
                        component(SAVINGS_RATE, snapshot.getSavingsRate()),
                        component(DEBT_TO_INCOME, snapshot.getDebtToIncome()),
                        component(BUDGET_ADHERENCE, snapshot.getBudgetAdherence())));
    }

    private static FinancialHealthResponseComponentsInner component(
            FinancialHealthResponseComponentsInnerType type, HealthComponent component) {
        var reason = component.unavailableReason();
        return new FinancialHealthResponseComponentsInner(
                        type,
                        component.available(),
                        component.value(),
                        component.score(),
                        component.weight(),
                        component.details())
                .unavailableReason(
                        reason == null
                                ? null
                                : FinancialHealthResponseComponentsInnerUnavailableReason.fromValue(
                                        reason.name()));
    }
}
