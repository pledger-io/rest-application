package com.jongsoft.finance.extension;

import com.jongsoft.lang.time.Range;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static io.restassured.RestAssured.given;

public class PledgerRequests {
    private final RequestSpecification requestSpecification;
    private final Function<String, String> bearerTokenProvider;
    private String authenticatedUser;

    public PledgerRequests(
            RequestSpecification requestSpecification,
            Function<String, String> bearerTokenProvider) {
        this.requestSpecification = requestSpecification;
        this.bearerTokenProvider = bearerTokenProvider;
    }

    public void authenticate(String username) {
        authenticatedUser = username;
    }

    public RequestSpecification bankConnections() {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .contentType(ContentType.JSON)
                .basePath("/v2/api/bank-connections");
    }

    public ValidatableResponse createBankConnection(String sourceId, long accountId, LocalDate startDate, boolean generateAccounts) {
        return given(requestSpecification)
            .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
            .contentType(ContentType.JSON)
            .basePath("/v2/api/bank-connections")
            .body(Map.of(
                "links",
                List.of(Map.of(
                    "sourceId", sourceId,
                    "accountId", accountId,
                    "startDate", startDate.toString(),
                    "generateAccounts", generateAccounts))))
            .post()
            .then()
            .log().ifValidationFails();
    }

    public ValidatableResponse removeBankConnection(long bankConnectionId) {
        return given(requestSpecification)
            .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
            .contentType(ContentType.JSON)
            .basePath("/v2/api/bank-connections")
            .delete("/{id}", bankConnectionId)
            .then()
            .log().ifValidationFails();
    }

    public ValidatableResponse createBankAccount(Map<String, String> bankAccount) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .contentType(ContentType.JSON)
                .body(bankAccount)
                .when()
                .post("/v2/api/accounts")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse updateBankAccount(long id, Map<String, String> bankAccount) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .body(bankAccount)
                .when()
                .put("/v2/api/accounts/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchBankAccount(long id) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .pathParam("id", id)
                .when()
                .get("/v2/api/accounts/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteBankAccount(long id) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .pathParam("id", id)
                .when()
                .delete("/v2/api/accounts/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse reconcileAccount(long id, int year, double open, double close) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .body(Map.of("period", year, "balance", Map.of("start", open, "end", close)))
                .when()
                .post("/v2/api/accounts/{id}/reconcile")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse createSavingGoal(
            long id, String name, double goal, LocalDate targetDate) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .body(Map.of("name", name, "goal", goal, "targetDate", targetDate.toString()))
                .when()
                .post("/v2/api/accounts/{id}/saving-goals")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse updateSavingGoal(
            long accountId, long savingGoalId, double goal, LocalDate targetDate) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", accountId)
                .pathParam("savingGoalId", savingGoalId)
                .body(Map.of("goal", goal, "targetDate", targetDate.toString()))
                .when()
                .put("/v2/api/accounts/{id}/saving-goals/{savingGoalId}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchSavingGoals(long accountId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("id", accountId)
                .when()
                .get("/v2/api/accounts/{id}/saving-goals")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse reserveMoneyForSavingGoal(
            long accountId, long savingGoalId, double amount) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", accountId)
                .pathParam("goal-id", savingGoalId)
                .body(Map.of("amount", amount))
                .when()
                .post("/v2/api/accounts/{id}/saving-goals/{goal-id}/make-reservation")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteSavingGoal(long accountId, long savingGoalId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", accountId)
                .pathParam("savingGoalId", savingGoalId)
                .when()
                .delete("/v2/api/accounts/{id}/saving-goals/{savingGoalId}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse searchBankAccounts(
            int offset, int limit, List<String> type, String accountName) {
        var request =
                given(requestSpecification)
                        .header(
                                "Authorization",
                                "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                        .log()
                        .ifValidationFails()
                        .queryParam("offset", offset)
                        .queryParam("numberOfResults", limit);

        if (!type.isEmpty()) {
            request.queryParam("type", type);
        }
        if (accountName != null) {
            request.queryParam("accountName", accountName);
        }

        return request.when().get("/v2/api/accounts").then().log().ifValidationFails();
    }

    public ValidatableResponse createCategory(String name, String description) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(Map.of("name", name, "description", description))
                .when()
                .post("/v2/api/categories")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchCategory(long id) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .when()
                .get("/v2/api/categories/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse updateCategory(long id, String name, String description) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .body(Map.of("name", name, "description", description))
                .when()
                .put("/v2/api/categories/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteCategory(long id) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .when()
                .delete("/v2/api/categories/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse searchCategories(int offset, int limit, String name) {
        var request =
                given(requestSpecification)
                        .header(
                                "Authorization",
                                "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                        .log()
                        .ifValidationFails()
                        .queryParam("offset", offset)
                        .queryParam("numberOfResults", limit);
        if (name != null) {
            request.queryParam("name", name);
        }

        return request.when().get("/v2/api/categories").then().log().ifValidationFails();
    }

    public ValidatableResponse createContract(
            long accountId,
            String name,
            String description,
            LocalDate startDate,
            LocalDate endDate) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(
                        Map.of(
                                "company", Map.of("id", accountId),
                                "name", name,
                                "description", description,
                                "start", startDate.toString(),
                                "end", endDate.toString()))
                .when()
                .post("/v2/api/contracts")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchContract(long contractId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("id", contractId)
                .when()
                .get("/v2/api/contracts/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse updateContract(
            long contractId,
            String name,
            String description,
            LocalDate startDate,
            LocalDate endDate) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", contractId)
                .body(
                        Map.of(
                                "name",
                                name,
                                "description",
                                description,
                                "start",
                                startDate.toString(),
                                "end",
                                endDate.toString()))
                .when()
                .put("/v2/api/contracts/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse warnBeforeContractExpires(long contractId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", contractId)
                .when()
                .post("/v2/api/contracts/{id}/warn-before-expiration")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteContract(long contractId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("id", contractId)
                .when()
                .delete("/v2/api/contracts/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse searchContracts(String name, String status) {
        var request =
                given(requestSpecification)
                        .header(
                                "Authorization",
                                "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                        .log()
                        .ifValidationFails();

        if (name != null) {
            request.queryParam("name", name);
        }
        if (status != null) {
            request.queryParam("status", status);
        }

        return request.when().get("/v2/api/contracts").then().log().ifValidationFails();
    }

    public ValidatableResponse createTag(String name) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(Map.of("name", name))
                .when()
                .post("/v2/api/tags")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse searchTags(String name) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .queryParam("name", name)
                .when()
                .get("/v2/api/tags")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteTag(String name) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("name", name)
                .when()
                .delete("/v2/api/tags/{name}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchAccountTypes() {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .get("/v2/api/account-types")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse createExport() {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .get("/v2/api/export")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse exportTransactions() {
        return given(requestSpecification)
            .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
            .log()
            .ifValidationFails()
            .get("/v2/api/export/transactions")
            .then()
            .log()
            .ifValidationFails();
    }

    public ValidatableResponse importProfile(String resourceFile) throws IOException {
        var importingFile = PledgerRequests.class.getResourceAsStream(resourceFile);
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(importingFile.readAllBytes())
                .post("/v2/api/import")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse createScheduleMonthly(
            long sourceAccount, long destinationAccount, String name, double amount) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(
                        Map.of(
                                "name",
                                name,
                                "amount",
                                amount,
                                "schedule",
                                Map.of("interval", 1, "periodicity", "MONTHS"),
                                "transferBetween",
                                Map.of(
                                        "source", Map.of("id", sourceAccount),
                                        "destination", Map.of("id", destinationAccount))))
                .when()
                .post("/v2/api/schedules")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse patchScheduleDateRange(
            long scheduleId, LocalDate startDate, LocalDate endDate) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", scheduleId)
                .body(
                        Map.of(
                                "activeBetween",
                                Map.of(
                                        "startDate", startDate.toString(),
                                        "endDate", endDate.toString())))
                .when()
                .patch("/v2/api/schedules/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchSchedule(long scheduleId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("id", scheduleId)
                .when()
                .get("/v2/api/schedules/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteSchedule(long scheduleId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("id", scheduleId)
                .when()
                .delete("/v2/api/schedules/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse searchSchedules(List<Integer> accounts, Integer contractId) {
        var request =
                given(requestSpecification)
                        .header(
                                "Authorization",
                                "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                        .log()
                        .ifValidationFails();
        if (accounts != null) {
            request.queryParam("account", accounts);
        }
        if (contractId != null) {
            request.queryParam("contract", contractId);
        }

        return request.when().get("/v2/api/schedules").then().log().ifValidationFails();
    }

    public ValidatableResponse createTransaction(
            long fromAccount,
            long toAccount,
            double amount,
            String currency,
            LocalDate date,
            String description) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(
                        Map.of(
                                "date", date.toString(),
                                "currency", currency,
                                "description", description,
                                "amount", amount,
                                "source", fromAccount,
                                "target", toAccount))
                .when()
                .post("/v2/api/transactions")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchTransaction(long id) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .pathParam("id", id)
                .when()
                .get("/v2/api/transactions/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse splitTransaction(long id, Map<String, Double> splits) {
        List<Map<String, Object>> splitTransactions = new ArrayList<>();
        splits.forEach((key, value) -> splitTransactions.add(Map.of("amount", value, "description", key)));

        return given(requestSpecification)
            .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
            .log()
            .ifValidationFails()
            .contentType(ContentType.JSON)
            .pathParam("id", id)
            .body(splitTransactions)
            .when()
            .patch("/v2/api/transactions/{id}")
            .then()
            .log()
            .ifValidationFails();
    }

    public ValidatableResponse updateTransaction(
            long id,
            long fromAccount,
            long toAccount,
            String description,
            double amount,
            LocalDate date,
            Long categoryId,
            Long expenseId,
            Long contractId,
            String tag) {
        var body = new HashMap<String, Object>();
        body.put("source", fromAccount);
        body.put("target", toAccount);
        body.put("date", date.toString());
        body.put("description", description);
        body.put("amount", amount);
        body.put("currency", "EUR");

        if (categoryId != null) {
            body.put("category", categoryId);
        }
        if (expenseId != null) {
            body.put("expense", expenseId);
        }
        if (contractId != null) {
            body.put("contract", contractId);
        }
        if (tag != null) {
            body.put("tags", List.of(tag));
        }

        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .body(body)
                .when()
                .put("/v2/api/transactions/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteTransaction(long id) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .pathParam("id", id)
                .when()
                .delete("/v2/api/transactions/{id}")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse searchTransactionsForAccounts(
            int offset, int limit, LocalDate startDate, LocalDate endDate, List<Long> accountIds) {
        var request =
                given(requestSpecification)
                        .header(
                                "Authorization",
                                "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                        .log()
                        .ifValidationFails()
                        .queryParam("offset", offset)
                        .queryParam("numberOfResults", limit)
                        .queryParam("startDate", startDate.toString())
                        .queryParam("endDate", endDate.toString());
        if (accountIds != null) {
            request.queryParam("account", accountIds);
        }

        return request.when().get("/v2/api/transactions").then().log().ifValidationFails();
    }

    public ValidatableResponse createAttachment(String resourceLocation) {
        var file = getClass().getResource(resourceLocation).getFile();
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.MULTIPART)
                .multiPart("upload", new File(file))
                .when()
                .post("/v2/api/files")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchAttachment(String fileCode) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .get("/v2/api/files/" + fileCode)
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse deleteAttachment(String fileCode) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .delete("/v2/api/files/" + fileCode)
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse createBatchConfig(String name, String type, String fileCode) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(
                        Map.of(
                                "name", name,
                                "type", type,
                                "fileCode", fileCode))
                .when()
                .post("/v2/api/batch-importer-config")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse createBatchJob(String configuration, String fileCode) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(
                        Map.of(
                                "configuration", configuration,
                                "fileToken", fileCode))
                .when()
                .post("/v2/api/batch-importer")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchBatchJobs() {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .queryParam("offset", 0)
                .queryParam("numberOfResults", 10)
                .when()
                .get("/v2/api/batch-importer")
                .then()
                .log().ifError();
    }

    public ValidatableResponse fetchBatchJob(String batchSlug) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .when()
                .get("/v2/api/batch-importer/" + batchSlug)
                .then()
                .log().ifError();
    }

    public ValidatableResponse fetchAccountReview(String jobSlug) {
        var request = given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .contentType(ContentType.JSON);
        if (jobSlug != null) {
            request.queryParam("jobSlug", jobSlug);
        }
        return request.when()
                .get("/v2/api/batch-importer/account-review")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse resolveAccountReview(String jobSlug, String taskId, long accountId) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .contentType(ContentType.JSON)
                .body(Map.of("jobSlug", jobSlug, "taskId", taskId, "accountId", accountId))
                .when()
                .post("/v2/api/batch-importer/account-review")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchBatchTasks(String batchSlug) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .when()
                .get("/v2/api/batch-importer/" + batchSlug + "/tasks")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse completeBatchTask(
            String batchSlug, String task, Map<String, Object> data) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(Map.of("name", task, "variables", data))
                .when()
                .post("/v2/api/batch-importer/" + batchSlug + "/tasks")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchFinancialHealth() {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .when()
                .get("/v2/api/financial-health")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse fetchFinancialHealthHistory(int months) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .queryParam("months", months)
                .when()
                .get("/v2/api/financial-health/history")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse computeBalance(
            Range<LocalDate> range, List<Long> accountIds, List<Long> categories) {
        return given(requestSpecification)
                .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
                .log()
                .ifValidationFails()
                .contentType(ContentType.JSON)
                .body(
                        Map.of(
                                "range",
                                        Map.of(
                                                "startDate", range.from().toString(),
                                                "endDate", range.until().toString()),
                                "accounts", accountIds,
                                "categories", categories))
                .when()
                .post("/v2/api/balance")
                .then()
                .log()
                .ifValidationFails();
    }

    public ValidatableResponse computeBalanceSplitAccount(
        Range<LocalDate> range, List<Long> accountIds, List<Long> categories) {
        return given(requestSpecification)
            .header("Authorization", "Bearer " + bearerTokenProvider.apply(authenticatedUser))
            .log()
            .ifValidationFails()
            .contentType(ContentType.JSON)
            .body(                        Map.of(
                "range",
                Map.of(
                    "startDate", range.from().toString(),
                    "endDate", range.until().toString()),
                "accounts", accountIds,
                "categories", categories))
            .when()
            .post("/v2/api/balance/account")
            .then()
            .log()
            .ifValidationFails();
    }
}
