package com.jongsoft.finance.health.adapter.rest;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.health.adapter.api.HealthSnapshotProvider;
import com.jongsoft.finance.health.domain.commands.ComputeHealth;
import com.jongsoft.finance.rest.FinancialHealthApi;
import com.jongsoft.finance.rest.model.FinancialHealthResponse;
import com.jongsoft.lang.Dates;

import io.micronaut.http.annotation.Controller;
import io.micronaut.validation.Validated;

import java.time.YearMonth;
import java.util.List;

@Controller
@Validated
public class FinancialHealthController implements FinancialHealthApi {
    private final HealthSnapshotProvider healthSnapshotProvider;

    public FinancialHealthController(HealthSnapshotProvider healthSnapshotProvider) {
        this.healthSnapshotProvider = healthSnapshotProvider;
    }

    @Override
    public FinancialHealthResponse getFinancialHealth(Integer year, Integer month) {
        var current = YearMonth.now();
        var period = YearMonth.of(
                year == null ? current.getYear() : year,
                month == null ? current.getMonthValue() : month);
        if (period.isAfter(current)) {
            throw StatusException.badRequest("The indicated period cannot be in the future.");
        }

        var health = healthSnapshotProvider.lookup(period).getOrSupply(() -> {
            ComputeHealth.computeHealth(period);
            return healthSnapshotProvider
                    .lookup(period)
                    .getOrThrow(() ->
                            StatusException.internalError("Could not compute financial health"));
        });

        return FinancialHealthMapper.toResponse(health);
    }

    @Override
    public List<FinancialHealthResponse> getFinancialHealthHistory(Integer months) {
        YearMonth end = YearMonth.now();
        YearMonth start = end.minusMonths(months);

        return healthSnapshotProvider.lookup(Dates.range(start, end)).stream()
                .map(FinancialHealthMapper::toResponse)
                .toList();
    }
}
