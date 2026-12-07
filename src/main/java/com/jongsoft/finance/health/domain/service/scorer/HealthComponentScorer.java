package com.jongsoft.finance.health.domain.service.scorer;

import com.jongsoft.finance.health.domain.commands.HealthComponentComputed.ComponentType;
import com.jongsoft.finance.health.domain.model.HealthComponent;
import com.jongsoft.finance.health.domain.model.HealthSnapshot;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;

public interface HealthComponentScorer {
    ComponentType type();

    HealthComponent score(Window window, BigDecimal income);

    record Window(YearMonth start, YearMonth endExclusive, Currency currency) {}

    static Window windowFor(boolean provisional, HealthSnapshot healthSnapshot) {
        YearMonth endExclusive = provisional
                ? healthSnapshot.getPeriod()
                : healthSnapshot.getPeriod().plusMonths(1);
        return new Window(
                endExclusive.minusMonths(healthSnapshot.getConfiguration().windowMonths()),
                endExclusive,
                healthSnapshot.getCurrency());
    }
}
