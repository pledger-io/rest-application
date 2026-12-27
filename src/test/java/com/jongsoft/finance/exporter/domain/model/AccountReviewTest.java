package com.jongsoft.finance.exporter.domain.model;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

class AccountReviewTest {

    @Test
    void countEveryRowButBoundExamplesAcrossJobs() {
        var combined = AccountReview.combine(List.of(
                task("a", true, 3), task("b", true, 4), task("c", true, 1), task("d", true, 2)));

        Assertions.assertThat(combined.affectedTransactions()).isEqualTo(10);
        Assertions.assertThat(combined.decisions()).singleElement().satisfies(decision -> {
            Assertions.assertThat(decision.tasks()).hasSize(4);
            Assertions.assertThat(decision.review().affectedTransactions()).isEqualTo(10);
            Assertions.assertThat(decision.review().examples()).hasSize(3);
        });
    }

    @Test
    void keepRestrictedAndLegacyTasksSeparateWithoutInventingCounts() {
        var combined = AccountReview.combine(List.of(
                task("a", true, 2), task("b", false, 1), task("c", false, null)));

        Assertions.assertThat(combined.decisions())
            .hasSize(3)
            .anySatisfy(decision -> {
                Assertions.assertThat(decision.tasks().getFirst().jobSlug()).isEqualTo("a");
                Assertions.assertThat(decision.review().affectedTransactions())
                    .isNotNull()
                    .isEqualTo(2);
            });
        Assertions.assertThat(combined.affectedTransactions()).isEqualTo(3);
    }

    private AccountReview.PendingTask task(String slug, boolean shareable, Integer count) {
        var example = new UserTask.Example(
                LocalDate.of(2026, 12, 1), BigDecimal.ONE, "EUR", "Coffee", 1L, "Checking");
        return new AccountReview.PendingTask(
                new AccountReview.Reference(slug, "Cafe"),
                "Cafe",
                "",
                shareable,
                new UserTask.Review(null, count, count == null ? List.of() : List.of(example)));
    }
}
