package com.jongsoft.finance.exporter;

import com.jongsoft.finance.RestTestSetup;
import com.jongsoft.finance.banking.types.TransactionType;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;
import com.jongsoft.finance.exporter.adapter.api.RemoteBankAccess;
import com.jongsoft.finance.exporter.domain.commands.BankDataStaged;
import com.jongsoft.finance.exporter.domain.commands.ProcessBankData;
import com.jongsoft.finance.exporter.domain.model.BankConnectionGrant;
import com.jongsoft.finance.exporter.domain.model.RemoteBankSource;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.finance.extension.PledgerContext;
import com.jongsoft.finance.extension.PledgerRequests;
import io.micronaut.context.annotation.Property;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.annotation.MockBean;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.jongsoft.finance.extension.fixtures.RemoteBankingFixture.createBankConnectionGrant;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Regression - Remote bank synchronization")
@Property(name = "application.schedules.importer.import-runs.cron", value = "0 0 0 1 1 *")
class RemoteBankTest extends RestTestSetup {

    @Inject
    RemoteBankAccess remoteBankAccess;

    @Inject
    ObjectMapper objectMapper;

    @MockBean
    @Replaces(RemoteBankAccess.class)
    RemoteBankAccess remoteBankAccess() {
        return mock(RemoteBankAccess.class);
    }

    @Test
    @DisplayName("A CSV and a bank snapshot share one owner-scoped decision")
    void crossSourceReview(PledgerContext context, PledgerRequests requests) throws IOException {
        var owner = "bank-shared@account.local";
        var other = "bank-other@account.local";
        context.withUser(other);
        context.withUser(owner)
            .withBankAccount("Checking", "EUR", "default")
            .withDebtor("Employer", "EUR");
        requests.authenticate(owner);
        long target = requests.searchBankAccounts(0, 1, List.of("default"), "Checking")
            .extract().jsonPath().getLong("content[0].id");
        long merchant = requests.searchBankAccounts(0, 1, List.of("debtor"), "Employer")
            .extract().jsonPath().getLong("content[0].id");
        var source = UUID.randomUUID().toString();
        when(remoteBankAccess.discover(owner)).thenReturn(createBankConnectionGrant(owner, source));
        var connection = requests.createBankConnection(source, target, LocalDate.now(), false)
            .statusCode(201).extract().jsonPath();
        long id = connection.getLong("id");
        String config = requests.createAttachment("/exporter/configuration/valid-config.json")
            .statusCode(201).extract().jsonPath().getString("fileCode");
        requests.createBatchConfig("shared", "CSVImportProvider", config).statusCode(201);
        String csv = ImporterTest.waitingImport(requests, target);
        stage(owner, connection.getLong("links[0].id"), "Janssen PA", "NL69INGB0123454789", 1);
        ProcessBankData.processBankData();
        ProcessBankData.processBankData();
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() ->
            requests.fetchAccountReview(null).statusCode(200)
                .body("pendingDecisions", equalTo(1))
                .body("decisions[0].tasks", hasSize(2))
                .body("affectedTransactions", equalTo(2)));

        requests.authenticate(other);
        requests.bankConnections().get("/{id}", id).then().statusCode(404);
        requests.bankConnections().delete("/{id}", id).then().statusCode(404);
        requests.fetchAccountReview(null).statusCode(200).body("decisions", empty());

        requests.authenticate(owner);
        requests.resolveAccountReview(csv, "Janssen PA", merchant).statusCode(204);
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() ->
            requests.fetchBatchJobs().statusCode(200)
                .body("content.findAll { it.finished != null }", hasSize(2)));
    }

    @Test
    @DisplayName("Remote banks should be discovered")
    void remoteBanksDiscovered(PledgerContext context, PledgerRequests requests) {
        var owner = "bank-enabled@account.local";
        context.withUser(owner);
        var account = new RemoteBankSource("1234", "••••1234", "EUR");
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

        var source = new RemoteBankSource("12334", "••••1234", "EUR");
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

        var expired = Instant.now().minus(1, ChronoUnit.DAYS);
        when(remoteBankAccess.renew(owner, credentialRef))
            .thenReturn(new BankConnectionGrant(owner, credentialRef, expired, List.of(source)));
        requests.bankConnections().post("/{id}/renew", connectionId)
            .then().statusCode(200).body("status", equalTo("EXPIRED"));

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

    @Test
    @DisplayName("A waiting link does not block automatic posting on another link")
    void independentLinks(PledgerContext context, PledgerRequests requests) throws IOException {
        var owner = "bank-independent@account.local";
        LocalDate today = LocalDate.now();
        context.withUser(owner)
            .withBankAccount("First", "EUR", "default")
            .withBankAccount("Second", "EUR", "default")
            .withDebtor("Employer", "EUR");
        requests.authenticate(owner);

        long employerAccountId = requests.searchBankAccounts(0, 1, List.of("debtor"), "Employer")
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("content[0].id");

        long firstAccountId = requests.searchBankAccounts(0, 1, List.of("default"), "First")
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("content[0].id");

        String sourceId = UUID.randomUUID().toString();
        when(remoteBankAccess.discover(owner))
            .thenReturn(createBankConnectionGrant(owner, sourceId));

        long remoteLinkId = requests.createBankConnection(sourceId, firstAccountId, today, false)
            .statusCode(201)
            .extract()
            .jsonPath().getLong("links[0].id");

        stage(owner, remoteLinkId, "Unknown", 1);

        long secondAccountId = requests.searchBankAccounts(0, 1, List.of("default"), "Second")
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("content[0].id");
        String secondSourceId = UUID.randomUUID().toString();
        when(remoteBankAccess.discover(owner))
            .thenReturn(createBankConnectionGrant(owner, secondSourceId));

        long remoteLinkId2 = requests.createBankConnection(secondSourceId, secondAccountId, today, true)
            .statusCode(201)
            .extract()
            .jsonPath().getLong("links[0].id");

        stage(owner,remoteLinkId2, "Automatic", 2);

        ProcessBankData.processBankData();
        ProcessBankData.processBankData();

        requests.fetchBatchJobs()
            .statusCode(200)
            .body("content", hasSize(2));

        await().atMost(30, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.searchTransactionsForAccounts(
                    0, 10, today.minusDays(1), today.plusDays(1), List.of(secondAccountId))
                .statusCode(200)
                .body("content", hasSize(2)));

        requests.searchTransactionsForAccounts(
                0, 10, today.minusDays(1), today.plusDays(1), List.of(firstAccountId))
            .statusCode(200)
            .body("content", empty());

        String pendingJobSlug = requests.fetchBatchJobs()
            .statusCode(200)
            .body("content.findAll { it.finished == null }", hasSize(1))
            .extract()
            .jsonPath()
            .getString("content.find { it.finished == null }.slug");

        await().atMost(30, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchJob(pendingJobSlug)
                .statusCode(200)
                .body("status", equalTo("REVIEW"))
                .body("pendingDecisions", equalTo(1))
                .body("affectedTransactions", equalTo(1)));

        for (int count : List.of(15, 4, 7)) {
            stage(owner, remoteLinkId, "Unknown", count);
            ProcessBankData.processBankData();
        }
        requests.fetchBatchJobs().statusCode(200).body("content", hasSize(2));
        requests.fetchBatchJob(pendingJobSlug).body("affectedTransactions", equalTo(1));
        requests.bankConnections().get().then().statusCode(200)
            .body("links.flatten().backlog", containsInAnyOrder(26, 0));

        requests.resolveAccountReview(pendingJobSlug, "Unknown", employerAccountId)
            .statusCode(204);

        await().atMost(30, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchJob(pendingJobSlug)
                .statusCode(200)
                .body("status", equalTo("COMPLETED")));

        ProcessBankData.processBankData();
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() ->
            requests.searchTransactionsForAccounts(0, 100, today.minusDays(1), today.plusDays(1), List.of(firstAccountId))
                .statusCode(200).body("content", hasSize(27)));
        requests.fetchBatchJobs().statusCode(200).body("content", hasSize(3));
    }

    @Test
    @DisplayName("Disconnecting before the scheduled run prevents a new import")
    void skipDisconnectedLink(PledgerContext context, PledgerRequests requests) throws IOException {
        var owner = "bank-disconnected@account.local";
        context.withUser(owner)
            .withBankAccount("Checking", "EUR", "default");
        requests.authenticate(owner);

        long checkingAccountId = requests.searchBankAccounts(0, 1, List.of("default"), "Checking")
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("content[0].id");

        String sourceId = UUID.randomUUID().toString();
        when(remoteBankAccess.discover(owner))
            .thenReturn(createBankConnectionGrant(owner, sourceId));

        var createJsonPath = requests.createBankConnection(sourceId, checkingAccountId, LocalDate.now(), true)
            .statusCode(201)
            .extract()
            .jsonPath();
        long remoteLinkId = createJsonPath.getLong("links[0].id");
        long connectionId = createJsonPath.getLong("id");

        stage(owner, remoteLinkId, "Payroll", 1);

        requests.removeBankConnection(connectionId)
            .statusCode(204);

        ProcessBankData.processBankData();
        ProcessBankData.processBankData();

        requests.fetchBatchJobs().statusCode(200).body("content", empty());
        requests.searchTransactionsForAccounts(
                0, 10, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), List.of(checkingAccountId))
            .statusCode(200)
            .body("content", empty());
    }

    @Test
    @DisplayName("Include the last partial page and skip processed rows on the next run")
    void importAcrossPages(PledgerContext context, PledgerRequests requests) throws IOException {
        var owner = "bank-pages@account.local";
        context.withUser(owner)
            .withBankAccount("Checking", "EUR", "default")
            .withDebtor("Employer", "EUR");
        requests.authenticate(owner);

        long checkingAccountId = requests.searchBankAccounts(0, 1, List.of("default"), "Checking")
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("content[0].id");
        long employerAccountId = requests.searchBankAccounts(0, 1, List.of("debtor"), "Employer")
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("content[0].id");

        String sourceId = UUID.randomUUID().toString();
        when(remoteBankAccess.discover(owner))
            .thenReturn(createBankConnectionGrant(owner, sourceId));

        var createJsonPath = requests.createBankConnection(sourceId, checkingAccountId, LocalDate.now(), false)
            .statusCode(201)
            .extract()
            .jsonPath();
        long remoteLinkId = createJsonPath.getLong("links[0].id");

        stage(owner, remoteLinkId, "Payroll", 51);

        ProcessBankData.processBankData();
        ProcessBankData.processBankData();

        String pendingJobSlug = requests.fetchBatchJobs()
            .statusCode(200)
            .body("content.findAll { it.finished == null }", hasSize(1))
            .extract()
            .jsonPath()
            .getString("content.find { it.finished == null }.slug");

        await().atMost(30, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchJob(pendingJobSlug)
                .statusCode(200)
                .body("status", equalTo("REVIEW"))
                .body("pendingDecisions", equalTo(1))
                .body("affectedTransactions", equalTo(51)));

        requests.resolveAccountReview(pendingJobSlug, "Payroll", employerAccountId)
            .statusCode(204);

        await().atMost(30, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchJob(pendingJobSlug)
                .statusCode(200)
                .body("status", equalTo("COMPLETED")));

        ProcessBankData.processBankData();

        requests.fetchBatchJobs()
            .statusCode(200)
            .body("content", hasSize(1));

        var payments =
            IntStream.rangeClosed(1, 51).mapToObj(i -> "Payment " + i).toArray(String[]::new);
        requests.searchTransactionsForAccounts(
                0, 100, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), List.of(checkingAccountId))
            .statusCode(200)
            .body("content.description", containsInAnyOrder(payments));
    }

    private void stage(String owner, long link, String name, int count) throws IOException {
        stage(owner, link, name, null, count);
    }

    private void stage(String owner, long link, String name, String iban, int count) throws IOException {
        LocalDate today = LocalDate.now();
        InternalAuthenticationEvent.authenticate(owner);
        var collection = UUID.randomUUID();
        for (int i = 1; i <= count; i++) {
            var row = new TransactionDTO(
                BigDecimal.valueOf(i),
                null,
                i,
                TransactionType.DEBIT,
                "Payment " + i,
                today,
                today,
                today,
                iban,
                name,
                null,
                null,
                List.of(),
                UUID.randomUUID().toString());
            BankDataStaged.bankDataStaged(collection, link, row.externalId(), objectMapper.writeValueAsBytes(row));
        }
    }
}
