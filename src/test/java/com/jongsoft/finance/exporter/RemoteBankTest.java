package com.jongsoft.finance.exporter;

import com.jongsoft.finance.RestTestSetup;
import com.jongsoft.finance.exporter.adapter.api.RemoteBankAccess;
import com.jongsoft.finance.exporter.domain.model.BankConnectionGrant;
import com.jongsoft.finance.exporter.domain.model.RemoteBankSource;
import com.jongsoft.finance.extension.PledgerContext;
import com.jongsoft.finance.extension.PledgerRequests;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.test.annotation.MockBean;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Regression - Remote bank synchronization")
class RemoteBankTest extends RestTestSetup {

    @Inject
    RemoteBankAccess remoteBankAccess;

    @MockBean
    @Replaces(RemoteBankAccess.class)
    RemoteBankAccess remoteBankAccess() {
        return mock(RemoteBankAccess.class);
    }

    @Test
    @DisplayName("Remote banks should be discovered")
    void remoteBanksDiscovered(PledgerContext context, PledgerRequests requests) {
        var owner = "bank-enabled@account.local";
        context.withUser(owner);
        var account = new RemoteBankSource(UUID.randomUUID(), "••••1234", "EUR");
        when(remoteBankAccess.discover(owner))
            .thenReturn(new BankConnectionGrant(owner, UUID.randomUUID(), null, List.of(account)));

        requests.authenticate(owner);
        requests.bankConnections()
            .get("/accounts")
            .then()
            .statusCode(200)
            .body("maskedNumber", contains(account.maskedNumber()));
    }

    @Test
    @DisplayName("Create, renew and disconnect a remote banking connection")
    void userAddsRemoteBankingConnection(PledgerContext context, PledgerRequests requests) {
        var owner = "bank-connection@account.local";
        context.withUser(owner)
            .withBankAccount("Checking", "EUR", "default");
        requests.authenticate(owner);

        var accountId = requests.searchBankAccounts(0, 1, List.of("default"), "Checking")
            .statusCode(200)
            .extract().jsonPath().getInt("content[0].id");

        var source = new RemoteBankSource(UUID.randomUUID(), "••••1234", "EUR");
        var credentialRef = UUID.randomUUID();
        var startDate = LocalDate.now();
        var expiresAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(30, ChronoUnit.DAYS);
        var renewedUntil = expiresAt.plus(90, ChronoUnit.DAYS);
        when(remoteBankAccess.discover(owner))
            .thenReturn(new BankConnectionGrant(owner, credentialRef, expiresAt, List.of(source)));

        var connectionId = requests.bankConnections()
            .body(Map.of("links", List.of(Map.of(
                "sourceId", source.id().toString(),
                "accountId", accountId,
                "startDate", startDate.toString(),
                "applyRules", true))))
            .post()
            .then()
            .statusCode(201)
            .body("id", notNullValue())
            .body("status", equalTo("ACTIVE"))
            .body("expiresAt", equalTo(expiresAt.toString()))
            .body("links", hasSize(1))
            .body("links[0].accountId", equalTo(accountId))
            .body("links[0].maskedNumber", equalTo(source.maskedNumber()))
            .body("links[0].currency", equalTo("EUR"))
            .body("links[0].startDate", equalTo(startDate.toString()))
            .body("links[0].applyRules", equalTo(true))
            .body("links[0].generateAccounts", equalTo(false))
            .extract().jsonPath().getInt("id");

        when(remoteBankAccess.renew(owner, credentialRef))
            .thenReturn(new BankConnectionGrant(owner, credentialRef, renewedUntil, List.of(source)));

        requests.bankConnections()
            .post("/{id}/renew", connectionId)
            .then()
            .statusCode(200)
            .body("id", equalTo(connectionId))
            .body("status", equalTo("ACTIVE"))
            .body("expiresAt", equalTo(renewedUntil.toString()));

        requests.bankConnections()
            .get("/{id}", connectionId)
            .then()
            .statusCode(200)
            .body("expiresAt", equalTo(renewedUntil.toString()))
            .body("links[0].accountId", equalTo(accountId));

        requests.bankConnections()
            .delete("/{id}", connectionId)
            .then()
            .statusCode(204);

        requests.bankConnections()
            .get("/{id}", connectionId)
            .then()
            .statusCode(200)
            .body("status", equalTo("REVOKED"));
    }
}
