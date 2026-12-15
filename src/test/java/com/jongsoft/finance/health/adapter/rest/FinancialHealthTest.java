package com.jongsoft.finance.health.adapter.rest;

import com.jongsoft.finance.RestTestSetup;
import com.jongsoft.finance.extension.PledgerContext;
import com.jongsoft.finance.extension.PledgerRequests;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;

@DisplayName("Regression - Financial Health")
public class FinancialHealthTest extends RestTestSetup {

    @Test
    @DisplayName("Request the financial health for this month")
    void createForCurrentMonth(PledgerContext pledgerContext, PledgerRequests requests) {
        var user = "financial-health@account.local";
        var currentMonth = YearMonth.now();
        var lastMonth = currentMonth.minusMonths(1);
        pledgerContext.withUser(user)
            .withBankAccount("Checking", "EUR", "default")
            .withDebtor("Employer", "EUR")
            .withCreditor("Landlord", "EUR")
            .withTransaction("Employer", "Checking", 1000)
                .on(lastMonth.atDay(1))
                .upsert()
            .withTransaction("Checking", "Landlord", 900)
                .on(lastMonth.atDay(2))
                .upsert()
            .withTransaction("Checking", "Landlord", 900)
                .on(currentMonth.atDay(1))
                .upsert();
        requests.authenticate(user);

        requests.fetchFinancialHealth()
            .statusCode(200)
            .body("period", equalTo(currentMonth.toString()))
            .body("status", equalTo("PROVISIONAL"))
            .body("currency", equalTo("EUR"))
            .body("score", equalTo(75))
            .body("rating", equalTo("GOOD"))
            .body("components.find { it.type == 'SAVINGS_RATE' }.score", equalTo(50))
            .body("components.find { it.type == 'DEBT_TO_INCOME' }.score", equalTo(100))
            .body("components.find { it.type == 'BUDGET_ADHERENCE' }.unavailableReason", equalTo("NO_BUDGET"));
    }

    @Test
    @DisplayName("Return only the requested completed months, oldest first")
    void fetchFinancialHealthHistory(PledgerContext pledgerContext, PledgerRequests requests) {
        var user = "financial-health-history@account.local";
        var currentMonth = YearMonth.now();
        var lastMonth = currentMonth.minusMonths(1);
        var firstMonth = currentMonth.minusMonths(2);
        pledgerContext.withUser(user)
            .withBankAccount("Checking", "EUR", "default")
            .withDebtor("Employer", "EUR")
            .withCreditor("Landlord", "EUR")
            .withTransaction("Employer", "Checking", 1000)
                .on(firstMonth.atDay(1))
                .upsert()
            .withTransaction("Checking", "Landlord", 900)
                .on(lastMonth.atDay(2))
                .upsert()
            .withFinancialHealth(currentMonth)
            .withFinancialHealth(lastMonth)
            .withFinancialHealth(firstMonth)
            .withFinancialHealth(currentMonth.minusMonths(3));
        requests.authenticate(user);

        requests.fetchFinancialHealthHistory(2)
            .statusCode(200)
            .body("period", contains(firstMonth.toString(), lastMonth.toString()))
            .body("status", contains("COMPLETE", "COMPLETE"))
            .body("score", contains(100, 75));
    }
}
