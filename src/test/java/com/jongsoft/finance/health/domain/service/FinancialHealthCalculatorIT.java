package com.jongsoft.finance.health.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jongsoft.finance.JpaTestSetup;
import com.jongsoft.finance.health.adapter.api.HealthSnapshotProvider;
import com.jongsoft.finance.health.domain.commands.ComputeHealth;
import com.jongsoft.finance.health.domain.commands.HealthComponentComputed.ComponentType;
import com.jongsoft.finance.health.domain.service.scorer.HealthComponentScorer;
import com.jongsoft.finance.health.domain.service.scorer.HealthComponentScorer.Window;
import com.jongsoft.finance.health.types.HealthRating;
import com.jongsoft.finance.health.types.HealthSnapshotStatus;
import com.jongsoft.finance.health.types.UnavailableReason;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;

@DisplayName("IT - Health score computations")
class FinancialHealthCalculatorIT extends JpaTestSetup {
    private static final YearMonth PERIOD = YearMonth.of(2019, 3);
    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Window WINDOW =
            new Window(PERIOD.minusMonths(2), PERIOD.plusMonths(1), EUR);

    @Inject
    private List<HealthComponentScorer> scorers;

    @Inject
    private HealthTransactions transactions;

    @Inject
    private HealthSnapshotProvider snapshots;

    @Inject
    private EntityManager entityManager;

    @BeforeEach
    void loadScoringData() {
        loadDataset("sql/clean-up.sql", "sql/base-setup.sql", "sql/health-scoring.sql");
    }

    @Test
    void workedExampleScoresSeventyOneGood() {
        ComputeHealth.computeHealth(PERIOD);
        entityManager.flush();
        entityManager.clear();

        var snapshot = snapshots.lookup(PERIOD).get();
        assertThat(snapshot.getStatus()).isEqualTo(HealthSnapshotStatus.COMPLETE);
        assertThat(snapshot.getConfiguration().algorithmVersion()).isEqualTo(1);
        assertThat(snapshot.getConfiguration().windowMonths()).isEqualTo(3);
        assertThat(snapshot.getCurrency()).isEqualTo(EUR);
        assertThat(snapshot.getSavingsRate().score()).isEqualTo(75);
        assertThat(snapshot.getDebtToIncome().score()).isEqualTo(71);
        assertThat(snapshot.getBudgetAdherence().score()).isEqualTo(66);
        assertThat(snapshot.getHealthScore().score()).isEqualTo(71);
        assertThat(snapshot.getHealthScore().rating()).isEqualTo(HealthRating.GOOD);
    }

    @Test
    @DisplayName("Saving threshold computations")
    void savingsThresholdsUseExpensesFromOwnAccounts() {
        var savings = scorer(ComponentType.SAVINGS);
        assertThat(savings.score(WINDOW, BigDecimal.valueOf(7650)).score()).isZero();
        assertThat(savings.score(WINDOW, BigDecimal.valueOf(8500)).score()).isEqualTo(50);
        assertThat(savings.score(WINDOW, BigDecimal.valueOf(9562.50)).score()).isEqualTo(100);
        assertThat(savings.score(WINDOW, BigDecimal.ZERO).unavailableReason())
                .isEqualTo(UnavailableReason.NO_INCOME);
    }

    @Test
    @DisplayName("Compute debt threshold with liabilities")
    void debtThresholdsUseOnlyLiabilityPayments() {
        var debt = scorer(ComponentType.DEBT);
        assertThat(debt.score(WINDOW, BigDecimal.valueOf(4500)).score()).isZero();
        assertThat(debt.score(WINDOW, BigDecimal.valueOf(9000)).score()).isEqualTo(71);
        assertThat(debt.score(WINDOW, BigDecimal.valueOf(15000)).score()).isEqualTo(100);
        assertThat(debt.score(WINDOW, BigDecimal.ZERO).unavailableReason())
                .isEqualTo(UnavailableReason.NO_INCOME);
    }

    @Test
    void noLiabilitiesScoresOneHundred() {
        entityManager
                .createNativeQuery("update account set type_id = 7 where id = 3")
                .executeUpdate();

        assertThat(scorer(ComponentType.DEBT).score(WINDOW, BigDecimal.ZERO).score())
                .isEqualTo(100);
    }

    @Test
    void noBudgetRedistributesWeights() {
        var february = PERIOD.minusMonths(1);
        ComputeHealth.computeHealth(february);
        entityManager.flush();
        entityManager.clear();

        var snapshot = snapshots.lookup(february).get();
        assertThat(snapshot.getBudgetAdherence().unavailableReason())
                .isEqualTo(UnavailableReason.NO_BUDGET);
        assertThat(snapshot.getSavingsRate().weight()).isEqualTo(0.5);
        assertThat(snapshot.getDebtToIncome().weight()).isEqualTo(0.5);
        assertThat(snapshot.getHealthScore().score()).isEqualTo(100);
    }

    @Test
    void budgetThresholdsUseRecordedSpending() {
        entityManager
                .createNativeQuery("delete from budget_period where expense_id <> 1")
                .executeUpdate();
        assertBudgetScore(221, 100);
        assertBudgetScore(220, 100);
        assertBudgetScore(200, 80);
        assertBudgetScore(176, 50);
        assertBudgetScore(146, 0);
    }

    @Test
    void budgetAveragesActiveMonthsAfterWeightingExpensesBySpend() {
        var budget = scorer(ComponentType.BUDGET);
        assertThat(budget.score(WINDOW, income()).score()).isEqualTo(66);
        assertThat(budget.score(
                                new Window(PERIOD.minusMonths(2), PERIOD.minusMonths(1), EUR),
                                income())
                        .unavailableReason())
                .isEqualTo(UnavailableReason.NO_BUDGET);

        entityManager
                .createNativeQuery("update budget set b_from = '2019-02-01' where id = 1")
                .executeUpdate();
        assertThat(budget.score(WINDOW, income()).score()).isEqualTo(83);
    }

    @Test
    void zeroIncomeSuppressesOverallScore() {
        var period = PERIOD.plusYears(1);
        ComputeHealth.computeHealth(period);
        entityManager.flush();
        entityManager.clear();

        var snapshot = snapshots.lookup(period).get();
        assertThat(snapshot.getStatus()).isEqualTo(HealthSnapshotStatus.INSUFFICIENT_DATA);
        assertThat(snapshot.getHealthScore().score()).isNull();
        assertThat(snapshot.getHealthScore().rating()).isNull();
    }

    @Test
    void currentMonthIsNotStored() {
        var current = YearMonth.now().plusMonths(1);

        ComputeHealth.computeHealth(current);

        assertThat(snapshots.lookup(current).isPresent()).isFalse();
    }

    private BigDecimal income() {
        return transactions.total(transactions.filter(WINDOW, true));
    }

    private void assertBudgetScore(int expected, int score) {
        entityManager
                .createNativeQuery("""
                update budget_period
                set bp_lower_bound = :lowerBound, bp_upper_bound = :upperBound
                where expense_id = 1
                """)
                .setParameter("lowerBound", expected - 1)
                .setParameter("upperBound", expected)
                .executeUpdate();
        entityManager.clear();

        assertThat(scorer(ComponentType.BUDGET).score(WINDOW, income()).score()).isEqualTo(score);
    }

    private HealthComponentScorer scorer(ComponentType type) {
        return scorers.stream()
                .filter(scorer -> scorer.type() == type)
                .findFirst()
                .orElseThrow();
    }
}
