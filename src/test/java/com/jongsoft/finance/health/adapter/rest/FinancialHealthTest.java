package com.jongsoft.finance.health.adapter.rest;

import static io.restassured.RestAssured.given;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import com.jongsoft.finance.core.domain.model.UserAccount;

import io.micronaut.context.annotation.Property;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.token.generator.AccessRefreshTokenGenerator;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.transaction.TransactionOperations;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.stream.IntStream;

@MicronautTest(
        environments = {"jpa", "demo", "security", "no-analytics"},
        transactional = false)
@Property(name = "flyway.datasources.default.enabled", value = "true")
@Property(name = "micronaut.security.enabled", value = "true")
class FinancialHealthTest {
    private static final String HEALTH = "/v2/api/financial-health";
    private static final String HISTORY = HEALTH + "/history";
    private static final String DEMO_USER = "sample@e";

    @Inject
    RequestSpecification http;

    @Inject
    AccessRefreshTokenGenerator tokens;

    @Inject
    TransactionOperations<EntityManager> database;

    @Test
    void currentMonthIsProvisionalAndDoesNotStoreASnapshot() {
        var current = YearMonth.now();

        assertThat(snapshotCount(current)).isZero();
        given(asUser(DEMO_USER))
                .get(HEALTH)
                .then()
                .statusCode(200)
                .body("period", equalTo(current.toString()))
                .body("status", equalTo("PROVISIONAL"))
                .body("score", notNullValue())
                .body("rating", notNullValue())
                .body("computedAt", notNullValue())
                .body("currency", equalTo("EUR"))
                .body(
                        "components.type",
                        containsInAnyOrder("SAVINGS_RATE", "DEBT_TO_INCOME", "BUDGET_ADHERENCE"));
        assertThat(snapshotCount(current)).isZero();
    }

    @Test
    void completedMonthIsStoredAndReused() {
        var period = YearMonth.of(2019, 3);

        assertThat(snapshotCount(period)).isZero();
        getPeriod(DEMO_USER, period)
                .statusCode(200)
                .body("status", equalTo("COMPLETE"))
                .body("algorithmVersion", equalTo(1));
        assertThat(snapshotCount(period)).isEqualTo(1);

        updateSnapshot(period, 1, 37, "AT_RISK");

        getPeriod(DEMO_USER, period)
                .statusCode(200)
                .body("score", equalTo(37))
                .body("rating", equalTo("AT_RISK"));
        assertThat(snapshotCount(period)).isEqualTo(1);
    }

    @Test
    void snapshotFromOlderAlgorithmIsReplaced() {
        var period = YearMonth.of(2019, 4);
        getPeriod(DEMO_USER, period).statusCode(200);
        updateSnapshot(period, 0, -1, "AT_RISK");

        getPeriod(DEMO_USER, period)
                .statusCode(200)
                .body("algorithmVersion", equalTo(1))
                .body("status", equalTo("COMPLETE"));
        assertThat(snapshotCount(period)).isEqualTo(1);
    }

    @Test
    void historyContainsCompletedMonthsInAscendingOrder() {
        var current = YearMonth.now();
        var periods = given(asUser(DEMO_USER))
                .queryParam("months", 3)
                .get(HISTORY)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("period", String.class);
        assertThat(periods)
                .containsExactly(
                        current.minusMonths(3).toString(),
                        current.minusMonths(2).toString(),
                        current.minusMonths(1).toString());

        var defaults = given(asUser(DEMO_USER))
                .get(HISTORY)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("period", String.class);
        assertThat(defaults)
                .containsExactlyElementsOf(IntStream.range(0, 12)
                        .mapToObj(i -> current.minusMonths(12 - i).toString())
                        .toList());
    }

    @Test
    void snapshotIsUserScopedAndNoIncomeProducesNullScoreAndRating() {
        var period = YearMonth.of(2019, 5);
        getPeriod(DEMO_USER, period).statusCode(200).body("status", equalTo("COMPLETE"));

        String otherUser = "health-no-income@example.test";
        UserAccount.create(otherUser, "test123");
        var response = getPeriod(otherUser, period)
                .statusCode(200)
                .body("status", equalTo("INSUFFICIENT_DATA"))
                .body("score", nullValue())
                .body("rating", nullValue())
                .body(
                        "components.find { it.type == 'SAVINGS_RATE' }.unavailableReason",
                        equalTo("NO_INCOME"))
                .body(
                        "components.find { it.type == 'BUDGET_ADHERENCE' }.unavailableReason",
                        equalTo("NO_BUDGET"))
                .extract()
                .jsonPath()
                .getMap("$");
        assertThat(response).containsKeys("score", "rating");
    }

    @Test
    void requiresBearerJwtAndValidParameters() {
        given(http).get(HEALTH).then().statusCode(401);
        given(http).get(HISTORY).then().statusCode(401);
        given(asUser(DEMO_USER)).queryParam("month", 13).get(HEALTH).then().statusCode(400);
        given(asUser(DEMO_USER)).queryParam("year", 0).get(HEALTH).then().statusCode(400);
        getPeriod(DEMO_USER, YearMonth.now().plusMonths(1)).statusCode(400);
        given(asUser(DEMO_USER)).queryParam("months", 0).get(HISTORY).then().statusCode(400);
        given(asUser(DEMO_USER)).queryParam("months", 25).get(HISTORY).then().statusCode(400);
        given(asUser(DEMO_USER))
                .queryParam("months", 1)
                .get(HISTORY)
                .then()
                .statusCode(200)
                .body("$", hasSize(1));
    }

    @Test
    void documentationPageAndSchemaAreServed() {
        given(http)
                .get("/spec/index.html")
                .then()
                .statusCode(200)
                .body(containsString("<rapi-doc"));
        given(http)
                .get("/spec/pledger.io-4.0.0.yml")
                .then()
                .statusCode(200)
                .body(containsString("operationId: getFinancialHealth"))
                .body(containsString("operationId: getFinancialHealthHistory"))
                .body(containsString("securitySchemes:\n    bearerAuth:"));
    }

    private RequestSpecification asUser(String username) {
        var token =
                tokens.generate(Authentication.build(username)).orElseThrow().getAccessToken();
        return given(http).auth().oauth2(token);
    }

    private ValidatableResponse getPeriod(String username, YearMonth period) {
        return asUser(username)
                .queryParam("year", period.getYear())
                .queryParam("month", period.getMonthValue())
                .get(HEALTH)
                .then()
                .log()
                .ifValidationFails();
    }

    private long snapshotCount(YearMonth period) {
        return database.executeRead(status -> (Long) status.getConnection()
                .createNativeQuery("""
                        select count(*) from financial_health_snapshot
                        where user_id = 1 and year_month_period = :period
                        """, Long.class)
                .setParameter("period", period.toString())
                .getSingleResult());
    }

    private void updateSnapshot(YearMonth period, int version, int score, String rating) {
        int updated = database.executeWrite(status -> status.getConnection()
                .createNativeQuery("""
                        update financial_health_snapshot
                        set algorithm_version = :version, score = :score, rating = :rating
                        where user_id = 1 and year_month_period = :period
                        """)
                .setParameter("version", version)
                .setParameter("score", score)
                .setParameter("rating", rating)
                .setParameter("period", period.toString())
                .executeUpdate());
        assertThat(updated).isEqualTo(1);
    }
}
