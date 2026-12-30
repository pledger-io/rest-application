package com.jongsoft.finance.exporter;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

import com.jongsoft.finance.RestTestSetup;
import com.jongsoft.finance.extension.PledgerContext;
import com.jongsoft.finance.extension.PledgerRequests;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@DisplayName("Regression - Profile import")
class ImporterTest extends RestTestSetup {

    @Test
    @DisplayName("Import a sample profile")
    void importSampleProfile(PledgerContext context, PledgerRequests requests) throws IOException {
        context.withUser("sample-profile-import@account.local")
            .withStorage();
        requests.authenticate("sample-profile-import@account.local");

        requests.importProfile("/exporter/importer/profile-sample.json")
            .statusCode(204);

        requests.searchBankAccounts(0, 10, List.of("default"), "Checking account")
            .statusCode(200)
            .body("content", hasSize(1))
            .body("content.name", hasItems("Checking account"))
            .body("content.account.bic", hasItems("COBADEFFXXX"))
            .body("content.account.iban", hasItems("DE89370400440532013000"));

        requests.searchBankAccounts(0, 10, List.of("debtor"), "Big Spender Enc.")
            .statusCode(200)
            .body("content", hasSize(1))
            .body("content.name", hasItems("Big Spender Enc."))
            .body("content.account.bic", hasItems("8DHE2DH"))
            .body("content.account.iban", hasItems("DE893704001230532013000"));

        requests.searchContracts("netflix", "ACTIVE")
            .statusCode(200)
            .body("$", hasSize(1))
            .body("[0].name", equalTo("Netflix updated subscription"))
            .body("[0].company.name", equalTo("Netflix"))
            .body("[0].start", equalTo("2026-01-01"));

        requests.searchTags("s")
            .statusCode(200)
            .body("$", hasSize(4))
            .body("$", hasItems("drinks", "groceries", "shopping", "streaming"));
    }

    @Test
    @DisplayName("Import CSV transactions")
    void importCSVTransactions(PledgerContext context, PledgerRequests requests) {
        context.withUser("csv-transaction-import@account.local")
            .withBankAccount("Checking account", "EUR", "default");
        requests.authenticate("csv-transaction-import@account.local");

        long accountId = requests.searchBankAccounts(0, 1, List.of("default"), "Checking account")
            .statusCode(200)
            .extract().jsonPath().getLong("content[0].id");

        String configCode = requests.createAttachment("/exporter/configuration/valid-config.json")
            .statusCode(201)
            .extract().body().jsonPath().getString("fileCode");

        requests.createBatchConfig("test-config", "CSVImportProvider", configCode)
            .statusCode(201)
            .body("name", equalTo("test-config"))
            .body("type", equalTo("CSVImportProvider"))
            .body("fileCode", equalTo(configCode));

        String batchFileCode = requests.createAttachment("/exporter/csv-files/single-deposit.csv")
            .statusCode(201)
            .body("fileCode", notNullValue())
            .extract().body().jsonPath().getString("fileCode");

        String batchSlug = requests.createBatchJob("test-config", batchFileCode)
            .statusCode(201)
            .body("slug", notNullValue())
            .body("config.name", equalTo("test-config"))
            .body("finished", nullValue())
            .extract().jsonPath().getString("slug");

        await()
            .atMost(15, TimeUnit.SECONDS)
            .pollInterval(1, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchTasks(batchSlug).statusCode(200));

        requests.fetchBatchJob(batchSlug)
            .statusCode(200)
            .body("source", equalTo("CSV"))
            .body("status", equalTo("SETUP"))
            .body("pendingDecisions", equalTo(0));

        Map<String, Object> configuration = requests.fetchBatchTasks(batchSlug)
            .statusCode(200)
            .body("$", hasSize(1))
            .body("[0].name", equalTo("configuration"))
            .extract().jsonPath().getMap("[0].variables");

        configuration.put("accountId", accountId);

        requests.completeBatchTask(batchSlug, "configuration", configuration)
            .statusCode(204);

        await()
            .atMost(30, TimeUnit.SECONDS)
            .pollInterval(1, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchTasks(batchSlug).statusCode(200));

        requests.fetchBatchJob(batchSlug)
            .statusCode(200)
            .body("source", equalTo("CSV"))
            .body("status", equalTo("REVIEW"))
            .body("affectedTransactions", equalTo(1))
            .body("pendingDecisions", equalTo(1));

        Map<String, Object> accountMappings = requests.fetchBatchTasks(batchSlug)
            .statusCode(200)
            .body("$", hasSize(1))
            .body("[0].id", equalTo("Janssen PA"))
            .body("[0].name", equalTo("account-mapping"))
            .body("[0].maskedIdentifier", equalTo("NL••••4789"))
            .body("[0].affectedTransactions", equalTo(1))
            .body("[0].examples", hasSize(1))
            .body("[0].examples[0].date", equalTo("2016-05-31"))
            .body("[0].examples[0].amount", equalTo(14.19F))
            .body("[0].examples[0].currency", equalTo("EUR"))
            .body("[0].examples[0].description", containsString("Factuur 123"))
            .body("[0].examples[0].description", not(containsString("NL69INGB")))
            .body("[0].examples[0].targetAccountName", equalTo("Checking account"))
            .body("[0].examples[0].targetAccountId", equalTo((int) accountId))
            .body("[0].variables", not(hasKey("examples")))
            .extract().jsonPath().getMap("[0].variables");

        context.withBankAccount("Janssen PA", "EUR", "debtor");
        long creditorId = requests.searchBankAccounts(0, 1, List.of("debtor"), "Janssen PA")
            .statusCode(200)
            .extract().jsonPath().getLong("content[0].id");

        context.withUser("other-reviewer@account.local")
            .withBankAccount("Other account", "EUR", "default");
        requests.authenticate("other-reviewer@account.local");
        requests.fetchBatchTasks(batchSlug).statusCode(404);
        long foreignId = requests.searchBankAccounts(0, 1, List.of("default"), "Other account")
            .statusCode(200).extract().jsonPath().getLong("content[0].id");
        requests.authenticate("csv-transaction-import@account.local");
        accountMappings.put("accountId", foreignId);
        requests.completeBatchTask(batchSlug, "Janssen PA", accountMappings).statusCode(404);
        accountMappings.put("accountId", creditorId);
        requests.completeBatchTask(batchSlug, "wrong-id", accountMappings).statusCode(400);
        var unknown = new java.util.HashMap<>(accountMappings);
        unknown.put("name", "Unknown");
        requests.completeBatchTask(batchSlug, "Unknown", unknown).statusCode(400);

        requests.completeBatchTask(batchSlug, "Janssen PA", accountMappings)
            .statusCode(204);

        await().atMost(30, TimeUnit.SECONDS)
                .pollInterval(1, TimeUnit.SECONDS)
                .until(
                        () ->
                                requests.fetchBatchJob(batchSlug)
                                                .extract()
                                                .jsonPath()
                                                .get("finished") != null);

        requests.searchTransactionsForAccounts(0, 10, LocalDate.parse("1900-01-01"),LocalDate.parse("2023-01-01"), List.of(accountId))
            .statusCode(200)
            .body("content", hasSize(1))
            .body("content[0].dates.transaction", equalTo("2016-05-31"))
            .body("content[0].destination.name", equalTo("Janssen PA"))
            .body("content[0].amount", equalTo(14.19F));
    }

    @Test
    @DisplayName("A single committed answer resumes both waiting jobs")
    void concurrentMappings(PledgerContext context, PledgerRequests requests) throws Exception {
        String owner = "shared-import-review@account.local";
        context.withUser(owner)
            .withBankAccount("Checking", "EUR", "default")
            .withBankAccount("First", "EUR", "debtor")
            .withBankAccount("Second", "EUR", "debtor");
        requests.authenticate(owner);
        long target = requests.searchBankAccounts(0, 1, List.of("default"), "Checking")
            .extract().jsonPath().getLong("content[0].id");
        String config = requests.createAttachment("/exporter/configuration/valid-config.json")
            .statusCode(201).extract().jsonPath().getString("fileCode");
        requests.createBatchConfig("shared", "CSVImportProvider", config).statusCode(201);

        String first = waitingImport(requests, target);
        String second = waitingImport(requests, target);
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> answer(requests, first, "First", barrier));
            var b = executor.submit(() -> answer(requests, second, "Second", barrier));
            var responses = List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
            assertThat(responses, containsInAnyOrder(204, 400));
            String winner = responses.getFirst() == 204 ? "First" : "Second";
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                requests.fetchBatchJob(first).body("status", equalTo("COMPLETED"));
                requests.fetchBatchJob(second).body("status", equalTo("COMPLETED"));
            });
            requests.searchTransactionsForAccounts(0, 10, LocalDate.parse("2016-01-01"),
                    LocalDate.parse("2016-12-31"), List.of(target))
                .statusCode(200)
                .body("content", hasSize(2))
                .body("content.destination.name", contains(winner, winner));
        }
    }

    @Test
    @DisplayName("Combined review keeps original task references and isolates conflicting identifiers")
    void combinedAccountReview(PledgerContext context, PledgerRequests requests) {
        String owner = "combined-review@account.local";
        context.withUser(owner)
            .withBankAccount("Checking", "EUR", "default")
            .withBankAccount("Merchant", "EUR", "debtor");
        requests.authenticate(owner);
        long target = requests.searchBankAccounts(0, 1, List.of("default"), "Checking")
            .extract().jsonPath().getLong("content[0].id");
        long merchant = requests.searchBankAccounts(0, 1, List.of("debtor"), "Merchant")
            .extract().jsonPath().getLong("content[0].id");
        String config = requests.createAttachment("/exporter/configuration/valid-config.json")
            .statusCode(201).extract().jsonPath().getString("fileCode");
        requests.createBatchConfig("shared", "CSVImportProvider", config).statusCode(201);

        String first = waitingImport(requests, target);
        String second = waitingImport(requests, target);
        String third = waitingImport(requests, target, "review-conflict.csv");
        requests.fetchAccountReview(null)
            .statusCode(200)
            .body("pendingDecisions", equalTo(3))
            .body("affectedTransactions", equalTo(5))
            .body("decisions", hasSize(3))
            .body("decisions[0].tasks.jobSlug", contains(first, second))
            .body("decisions[0].tasks.taskId", contains("Janssen PA", "Janssen PA"))
            .body("decisions[0].affectedTransactions", equalTo(2))
            .body("decisions[0].examples", hasSize(2))
            .body("decisions[0].maskedIdentifier", equalTo("NL••••4789"))
            .body("decisions[1].maskedIdentifier", equalTo("NL••••4789"))
            .body("decisions[1].tasks.jobSlug", contains(third))
            .body("decisions[2].name", equalTo("Market"))
            .body("decisions[2].affectedTransactions", equalTo(2))
            .body(not(containsString("NL12ABNA")));
        requests.fetchAccountReview(second)
            .statusCode(200)
            .body("pendingDecisions", equalTo(1))
            .body("affectedTransactions", equalTo(1))
            .body("decisions[0].tasks.jobSlug", contains(second));

        String other = "combined-review-other@account.local";
        context.withUser(other).withBankAccount("Private", "EUR", "default");
        requests.authenticate(other);
        long foreign = requests.searchBankAccounts(0, 1, List.of("default"), "Private")
            .extract().jsonPath().getLong("content[0].id");
        requests.fetchAccountReview(null).statusCode(200)
            .body("pendingDecisions", equalTo(0)).body("decisions", empty());
        requests.fetchAccountReview(first).statusCode(404);
        requests.resolveAccountReview(first, "Janssen PA", foreign).statusCode(404);
        requests.authenticate(owner);
        requests.resolveAccountReview(first, "Janssen PA", foreign).statusCode(404);
        requests.resolveAccountReview(first, "Janssen PA", merchant).statusCode(204);
        requests.resolveAccountReview(second, "Janssen PA", target).statusCode(409);

        requests.fetchAccountReview(null)
            .body("pendingDecisions", equalTo(2))
            .body("affectedTransactions", equalTo(3))
            .body("decisions[0].tasks.jobSlug", contains(third));
        requests.resolveAccountReview(third, "Market", merchant).statusCode(204);
        requests.resolveAccountReview(third, "Market", target).statusCode(409);
        requests.fetchAccountReview(third)
            .body("pendingDecisions", equalTo(1))
            .body("affectedTransactions", equalTo(1))
            .body("decisions[0].tasks[0].taskId", equalTo("Janssen PA"));
        requests.fetchBatchTasks(third).body("[0].id", equalTo("Janssen PA"));
        requests.resolveAccountReview(third, "Janssen PA", merchant).statusCode(204);
        requests.fetchAccountReview(null).body("pendingDecisions", equalTo(0))
            .body("affectedTransactions", equalTo(0)).body("decisions", empty());
    }

    static String waitingImport(PledgerRequests requests, long target) {
        return waitingImport(requests, target, "single-deposit.csv");
    }

    private static String waitingImport(PledgerRequests requests, long target, String input) {
        String file = requests.createAttachment("/exporter/csv-files/" + input)
            .statusCode(201).extract().jsonPath().getString("fileCode");
        String slug = requests.createBatchJob("shared", file)
            .statusCode(201).extract().jsonPath().getString("slug");
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() ->
            requests.fetchBatchTasks(slug).statusCode(200));
        Map<String, Object> config = requests.fetchBatchTasks(slug)
            .extract().jsonPath().getMap("[0].variables");
        config.put("accountId", target);
        requests.completeBatchTask(slug, "configuration", config).statusCode(204);
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() ->
            requests.fetchBatchJob(slug).body("status", equalTo("REVIEW")));
        return slug;
    }

    private int answer(PledgerRequests requests, String slug, String account, CyclicBarrier barrier)
            throws Exception {
        long id = requests.searchBankAccounts(0, 1, List.of("debtor"), account)
            .extract().jsonPath().getLong("content[0].id");
        Map<String, Object> mapping = requests.fetchBatchTasks(slug)
            .statusCode(200).extract().jsonPath().getMap("[0].variables");
        mapping.put("accountId", id);
        barrier.await(10, TimeUnit.SECONDS);
        return requests.completeBatchTask(slug, "Janssen PA", mapping).extract().statusCode();
    }

    @Test
    @DisplayName("Import with auto-create accounts")
    void importWithAutoCreate(PledgerContext context, PledgerRequests requests) {
        context.withUser("csv-transaction-import-create@account.local")
            .withBankAccount("Checking account", "EUR", "default");
        requests.authenticate("csv-transaction-import-create@account.local");

        long accountId = requests.searchBankAccounts(0, 1, List.of("default"), "Checking account")
            .statusCode(200)
            .extract().jsonPath().getLong("content[0].id");

        String configCode = requests.createAttachment("/exporter/configuration/valid-config.json")
            .statusCode(201)
            .extract().body().jsonPath().getString("fileCode");

        requests.createBatchConfig("test-config", "CSVImportProvider", configCode)
            .statusCode(201)
            .body("name", equalTo("test-config"))
            .body("type", equalTo("CSVImportProvider"))
            .body("fileCode", equalTo(configCode));

        String batchFileCode = requests.createAttachment("/exporter/csv-files/single-deposit.csv")
            .statusCode(201)
            .body("fileCode", notNullValue())
            .extract().body().jsonPath().getString("fileCode");

        String batchSlug = requests.createBatchJob("test-config", batchFileCode)
            .statusCode(201)
            .body("slug", notNullValue())
            .body("config.name", equalTo("test-config"))
            .body("finished", nullValue())
            .extract().jsonPath().getString("slug");

        await()
            .atMost(15, TimeUnit.SECONDS)
            .pollInterval(1, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchTasks(batchSlug).statusCode(200));

        Map<String, Object> configuration = requests.fetchBatchTasks(batchSlug)
            .statusCode(200)
            .body("$", hasSize(1))
            .body("[0].name", equalTo("configuration"))
            .extract().jsonPath().getMap("[0].variables");

        configuration.put("accountId", accountId);
        configuration.put("generateAccounts", true);
        configuration.put("applyRules", true);

        requests.completeBatchTask(batchSlug, "configuration", configuration)
            .statusCode(204);

        await().atMost(30, TimeUnit.SECONDS)
            .pollInterval(1, TimeUnit.SECONDS)
            .untilAsserted(() -> requests.fetchBatchJob(batchSlug)
                .statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("finished", notNullValue()));

        requests.searchBankAccounts(0, 10, List.of("debtor"), "Janssen PA")
            .statusCode(200)
            .body("content.name", contains("Janssen PA"));
    }
}
