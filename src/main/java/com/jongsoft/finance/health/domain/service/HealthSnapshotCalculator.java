package com.jongsoft.finance.health.domain.service;

import com.jongsoft.finance.core.adapter.api.CurrentUserProvider;
import com.jongsoft.finance.core.adapter.api.SettingProvider;
import com.jongsoft.finance.health.adapter.api.HealthSnapshotProvider;
import com.jongsoft.finance.health.domain.commands.ComputeHealth;
import com.jongsoft.finance.health.domain.model.HealthScoringModelV1;
import com.jongsoft.finance.health.domain.model.HealthSnapshot;
import com.jongsoft.finance.health.domain.service.scorer.HealthComponentScorer;

import io.micronaut.runtime.event.annotation.EventListener;

import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;

import java.time.YearMonth;
import java.util.List;

@Singleton
class HealthSnapshotCalculator {
    private final HealthSnapshotProvider snapshots;

    private final SettingProvider settings;
    private final CurrentUserProvider users;
    private final HealthTransactions transactions;
    private final List<HealthComponentScorer> scorers;

    HealthSnapshotCalculator(
            HealthSnapshotProvider snapshots,
            SettingProvider settings,
            CurrentUserProvider users,
            HealthTransactions transactions,
            List<HealthComponentScorer> scorers) {
        this.snapshots = snapshots;
        this.settings = settings;
        this.users = users;
        this.transactions = transactions;
        this.scorers = scorers;
    }

    @EventListener
    @Transactional
    void computeHealthSnapshot(ComputeHealth command) {
        YearMonth period = command.yearMonth();
        if (!period.isBefore(YearMonth.now())) {
            return;
        }

        snapshots.lookup(period).ifPresent(HealthSnapshot::invalidate);

        boolean provisional = period.equals(YearMonth.now());
        HealthSnapshot underCalculation = HealthSnapshot.of(
                period,
                settings.getBudgetAnalysisMonths(),
                HealthScoringModelV1.ALGORITHM_VERSION,
                users.currentUser().getPrimaryCurrency());

        var window = HealthComponentScorer.windowFor(provisional, underCalculation);
        var income = transactions.total(transactions.filter(window, true));

        int availableWeight = 0;
        int weightedScore = 0;
        for (var scorer : scorers) {
            var healthComponent = scorer.score(window, income);

            if (!healthComponent.available()) {
                continue;
            }
            int weight = HealthScoringModelV1.weight(scorer.type());
            availableWeight += weight;
            weightedScore += weight * healthComponent.score();

            switch (scorer.type()) {
                case DEBT ->
                    underCalculation.computedDebtScore(
                            healthComponent.value(),
                            healthComponent.score(),
                            healthComponent.weight(),
                            healthComponent.details());
                case BUDGET ->
                    underCalculation.computedBudget(
                            healthComponent.value(),
                            healthComponent.score(),
                            healthComponent.weight(),
                            healthComponent.details());
                case SAVINGS ->
                    underCalculation.computedSavings(
                            healthComponent.value(),
                            healthComponent.score(),
                            healthComponent.weight(),
                            healthComponent.details());
            }
        }

        int score = (int) Math.round((double) weightedScore / availableWeight);
        if (income.signum() == 0) {
            underCalculation.insufficientInformation();
        } else if (provisional) {
            underCalculation.markProvisional(score, HealthScoringModelV1.rating(score));
        } else {
            underCalculation.healthScoreComputed(score, HealthScoringModelV1.rating(score));
        }
    }
}
