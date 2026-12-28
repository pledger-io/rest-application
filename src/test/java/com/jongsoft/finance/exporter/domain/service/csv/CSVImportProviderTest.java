package com.jongsoft.finance.exporter.domain.service.csv;

import com.jongsoft.finance.JpaTestSetup;
import com.jongsoft.finance.banking.adapter.api.AccountProvider;
import com.jongsoft.finance.banking.domain.commands.CreateTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.LinkTransactionCommand;
import com.jongsoft.finance.banking.domain.commands.RegisterSynonymCommand;
import com.jongsoft.finance.banking.domain.model.Account;
import com.jongsoft.finance.banking.domain.model.TransactionCreationHandler;
import com.jongsoft.finance.banking.types.TransactionType;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.exporter.adapter.api.ImportConfigurationProvider;
import com.jongsoft.finance.exporter.adapter.api.ImportProvider;
import com.jongsoft.finance.exporter.domain.model.AccountMapping;
import com.jongsoft.finance.exporter.domain.model.AccountReview;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.BatchImportConfig;
import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.ImporterConfiguration;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
import com.jongsoft.finance.exporter.domain.service.BankImportProvider;
import com.jongsoft.finance.exporter.domain.service.ImporterProvider;
import com.jongsoft.finance.exporter.domain.service.TransactionConsumer;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.finance.exporter.domain.service.transaction.ImportProcess;
import com.jongsoft.lang.Control;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.annotation.MockBean;

import jakarta.inject.Inject;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

class CSVImportProviderTest extends JpaTestSetup {

    @Inject
    private AccountProvider accountProvider;

    @Inject
    private ImportConfigurationProvider configurationProvider;

    @Inject
    private ImportProvider importProvider;

    @Inject
    private CSVImportProvider csvImportProvider;

    @Inject
    private ObjectMapper objectMapper;

    @Inject
    private StorageService storageService;

    @MockBean
    @Replaces(StorageService.class)
    StorageService storageService() {
        return Mockito.mock(StorageService.class);
    }

    private String batchImportSlug;

    @BeforeEach
    void setup() {
        loadDataset("sql/clean-up.sql", "sql/base-setup.sql");
        BatchImportConfig.create("csv", "CSV Tester", "my-secret-files");
        this.batchImportSlug = BatchImport.create(
                        configurationProvider.lookup("CSV Tester").get(), "my-secret-import-files")
                .getSlug();
    }

    @Test
    @DisplayName("Load configuration file is missing")
    void loadConfiguration_fileMissing() {
        var importConfig = configurationProvider.lookup("CSV Tester").get();
        Assertions.assertThatException()
                .describedAs("No CSV configuration found on disk: my-secret-files")
                .isThrownBy(() -> csvImportProvider.loadConfiguration(importConfig))
                .isInstanceOf(IllegalStateException.class)
                .withMessage("No CSV configuration found on disk: my-secret-files");
    }

    @Test
    @DisplayName("Load configuration file that is valid")
    void loadConfiguration() throws IOException {
        Mockito.when(storageService.read("my-secret-files"))
                .thenReturn(Control.Option(getClass()
                        .getResourceAsStream("/exporter/configuration/valid-config.json")
                        .readAllBytes()));

        var importConfig = configurationProvider.lookup("CSV Tester").get();
        var configuration = csvImportProvider.loadConfiguration(importConfig);

        Assertions.assertThat(configuration)
                .isNotNull()
                .extracting(
                        CSVConfiguration::delimiter,
                        CSVConfiguration::headers,
                        CSVConfiguration::dateFormat,
                        CSVConfiguration::transactionTypeIndicator,
                        CSVConfiguration::columnRoles)
                .isEqualTo(List.of(
                        ",",
                        true,
                        "yyyyMMdd",
                        new TransactionTypeIndicator("Bij", "Af"),
                        List.of(
                                ColumnRole.DATE,
                                ColumnRole.OPPOSING_NAME,
                                ColumnRole.ACCOUNT_IBAN,
                                ColumnRole.OPPOSING_IBAN,
                                ColumnRole.IGNORE,
                                ColumnRole.CUSTOM_INDICATOR,
                                ColumnRole.AMOUNT,
                                ColumnRole.IGNORE,
                                ColumnRole.DESCRIPTION)));
    }

    @Test
    @DisplayName("Read transactions with single deposit")
    void readTransactions_deposit() throws IOException {
        Mockito.when(storageService.read("my-secret-import-files"))
                .thenReturn(Control.Option(getClass()
                        .getResourceAsStream("/exporter/csv-files/single-deposit.csv")
                        .readAllBytes()));

        var consumer = Mockito.mock(TransactionConsumer.class);
        var batchImport = importProvider.lookup(batchImportSlug).get();

        csvImportProvider.readTransactions(consumer, createCSVConfiguration(), batchImport);

        var transactionCaptor = ArgumentCaptor.forClass(TransactionDTO.class);
        Mockito.verify(consumer, Mockito.times(1)).accept(transactionCaptor.capture());

        var transaction = transactionCaptor.getValue();
        Assertions.assertThat(transaction.amount()).isEqualTo("14.19");
        Assertions.assertThat(transaction.opposingIBAN()).isEqualTo("NL69INGB0123454789");
        Assertions.assertThat(transaction.opposingName()).isEqualTo("Janssen PA");
        Assertions.assertThat(transaction.transactionDate()).isEqualTo("2016-05-31");
        Assertions.assertThat(transaction.type()).isEqualTo(TransactionType.DEBIT);
    }

    @Test
    @DisplayName("Read transactions with single withdrawal")
    void readTransactions_withdrawal() throws IOException {
        Mockito.when(storageService.read("my-secret-import-files"))
                .thenReturn(Control.Option(getClass()
                        .getResourceAsStream("/exporter/csv-files/single-withdrawal.csv")
                        .readAllBytes()));

        var consumer = Mockito.mock(TransactionConsumer.class);
        var batchImport = importProvider.lookup(batchImportSlug).get();

        csvImportProvider.readTransactions(consumer, createCSVConfiguration(), batchImport);

        var transactionCaptor = ArgumentCaptor.forClass(TransactionDTO.class);
        Mockito.verify(consumer, Mockito.times(1)).accept(transactionCaptor.capture());

        var transaction = transactionCaptor.getValue();
        Assertions.assertThat(transaction.amount()).isEqualTo("283.90");
        Assertions.assertThat(transaction.opposingIBAN()).isEqualTo("NL71INGB0009876543");
        Assertions.assertThat(transaction.opposingName()).isEqualTo("MW GA Pieterse");
        Assertions.assertThat(transaction.transactionDate()).isEqualTo("2016-05-31");
        Assertions.assertThat(transaction.type()).isEqualTo(TransactionType.CREDIT);
    }

    @Test
    @DisplayName("replays snapshot after restart")
    void replaysSnapshotAfterRestart(@TempDir Path root) throws IOException {
        var fixture = setupBatch(root);
        var storage = fixture.storage();
        var batch = fixture.batch();
        Files.writeString(
                root.resolve("input"),
                "header\n20160531,Shop,NL01,NL02,GT,Bij,123456789.123456789,_,Coffee\n");
        List<ImporterProvider<?>> providers = List.of(new CSVImportProvider(storage, objectMapper));
        var handler = Mockito.mock(TransactionCreationHandler.class);
        var candidate = Mockito.mock(Account.class);
        Mockito.when(candidate.getId()).thenReturn(2L);
        var accounts = Mockito.mock(AccountProvider.class);
        Mockito.when(accounts.lookup(Mockito.anyString())).thenReturn(Control.Option(candidate));
        var process = new ImportProcess(accounts, batch, storage, objectMapper);
        process.loadContext(providers);
        process.saveContext();
        process.loadContext(providers);
        Assertions.assertThat(process.isWaiting())
                .as("restored configuration task")
                .isTrue();
        process.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, false));
        process.saveContext();
        process.process(providers, _ -> "USD", handler);
        process.saveContext();
        process.cleanupSnapshot();
        var snapshot = root.resolve("batch/transactions.json");
        Assertions.assertThat(snapshot).exists();
        Files.delete(root.resolve("input"));

        var resumed = new ImportProcess(accounts, batch, storage, objectMapper);
        resumed.loadContext(providers);
        var preview = resumed.preview("Shop", 1).getFirst();
        Assertions.assertThat(preview.opposingIBAN()).isEqualTo("NL02");
        Assertions.assertThat(preview.accountIBAN()).isEqualTo("NL01");
        Assertions.assertThat(preview.amount()).isEqualTo("123456789.123456789");
        var staged = Files.readAllBytes(snapshot);
        Files.delete(snapshot);
        Assertions.assertThatThrownBy(() -> resumed.process(providers, _ -> "USD", handler))
                .isInstanceOf(IOException.class);
        Mockito.verifyNoInteractions(handler);
        Files.write(snapshot, staged);
        try (var _ = Mockito.mockStatic(LinkTransactionCommand.class)) {
            resumed.process(providers, _ -> "USD", handler);
        }
        var command = ArgumentCaptor.forClass(CreateTransactionCommand.class);
        Mockito.verify(handler).handleCreatedEvent(command.capture());
        Assertions.assertThat(command.getValue().amount()).isEqualTo("123456789.123456789");
        Assertions.assertThat(command.getValue().currency()).isEqualTo("USD");
        Assertions.assertThat(command.getValue().date()).isEqualTo("2016-05-31");
        Mockito.verify(storage).read("input");
        Mockito.when(batch.getFinished()).thenReturn(new java.util.Date());
        resumed.cleanupSnapshot();
        Assertions.assertThat(snapshot).doesNotExist();
    }

    private record Fixture(StorageService storage, BatchImport batch) {}

    private Fixture setupBatch(Path root) throws IOException {
        var storage = Mockito.mock(StorageService.class);
        Mockito.when(storage.getUploadPath()).thenReturn(root);
        Mockito.when(storage.store(Mockito.any())).thenAnswer(call -> {
            String token = UUID.randomUUID().toString();
            Files.write(root.resolve(token), (byte[]) call.getArgument(0));
            return token;
        });
        Mockito.when(storage.read(Mockito.anyString()))
                .thenAnswer(call -> Control.Option(
                        Files.readAllBytes(root.resolve(call.getArgument(0, String.class)))));
        Mockito.doAnswer(call ->
                        Files.deleteIfExists(root.resolve(call.getArgument(0, String.class))))
                .when(storage)
                .remove(Mockito.anyString());
        var batch = Mockito.mock(BatchImport.class);
        var config = Mockito.mock(BatchImportConfig.class);
        Mockito.when(batch.getConfig()).thenReturn(config);
        Mockito.when(batch.getSlug()).thenReturn("batch");
        Mockito.when(batch.getFileCode()).thenReturn("input");
        Mockito.when(config.getType()).thenReturn("CSVImportProvider");
        Mockito.when(config.getFileCode()).thenReturn("config");
        Files.write(
                root.resolve("config"),
                getClass()
                        .getResourceAsStream("/exporter/configuration/valid-config.json")
                        .readAllBytes());
        return new Fixture(storage, batch);
    }

    @Test
    void separateConflictsAcrossReviewAndPosting(@TempDir Path root) throws IOException {
        var fixture = setupBatch(root);
        var storage = fixture.storage();
        var batch = fixture.batch();
        Files.writeString(
                root.resolve("input"),
                "header\n"
                        + "20160531,Shop,NL01,NL01BANK1234567890,GT,Bij,5,_,Coffee\n".repeat(4)
                        + "20160531,Shop,NL01,nl01 bank1234567890,GT,Bij,6,_,Coffee\n"
                        + "20160531,Shop,NL01,NL02BANK1111111111,GT,Bij,7,_,Tea\n"
                        + "20160531,Shop,NL01,,GT,Bij,8,_,No identifier\n"
                        + "20160531,Other,NL01,NL03BANK2222222222,GT,Bij,9,_,Other\n");
        List<ImporterProvider<?>> providers = List.of(new CSVImportProvider(storage, objectMapper));
        var candidate = Mockito.mock(Account.class);
        Mockito.when(candidate.getId()).thenReturn(2L);
        Mockito.when(candidate.getIban()).thenReturn("NL01BANK1234567890");
        var accounts = Mockito.mock(AccountProvider.class);
        Mockito.when(accounts.lookup(Mockito.anyString())).thenReturn(Control.Option(candidate));
        var process = new ImportProcess(accounts, batch, storage, objectMapper);
        process.loadContext(providers);
        process.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, true));
        process.saveContext();
        var handler = Mockito.mock(TransactionCreationHandler.class);
        process.process(providers, _ -> "EUR", handler);
        process.saveContext();
        var resumed = new ImportProcess(accounts, batch, storage, objectMapper);
        resumed.loadContext(providers);
        var tasks = resumed.computeUserTasks(_ -> "Checking");
        Assertions.assertThat(tasks).hasSize(4);
        Assertions.assertThat(resumed.preview(tasks.getFirst().id(), 10)).hasSize(5);
        Assertions.assertThat(tasks).extracting(task -> task.id()).doesNotHaveDuplicates();
        Assertions.assertThat(tasks.getFirst().review().affectedTransactions()).isEqualTo(5);
        Assertions.assertThat(tasks.getFirst().review().examples()).hasSize(3);
        Assertions.assertThat(tasks.getFirst().review().maskedIdentifier()).isEqualTo("NL••••7890");
        Assertions.assertThat(tasks.get(2).review().maskedIdentifier()).isNull();
        try (var synonyms = Mockito.mockStatic(RegisterSynonymCommand.class);
                var links = Mockito.mockStatic(LinkTransactionCommand.class)) {
            long id = 10;
            for (var task : tasks) {
                var mapping = (AccountMapping) task.properties();
                resumed.completeTask(task.id(), new AccountMapping(mapping.name(), id++));
            }
            synonyms.verifyNoInteractions();
            resumed.process(providers, _ -> "EUR", handler);
        }
        var commands = ArgumentCaptor.forClass(CreateTransactionCommand.class);
        Mockito.verify(handler, Mockito.times(8)).handleCreatedEvent(commands.capture());
        Assertions.assertThat(commands.getAllValues())
                .extracting(CreateTransactionCommand::toAccount)
                .containsExactly(10L, 10L, 10L, 10L, 10L, 11L, 12L, 13L);
        Mockito.verify(storage).read("input");
    }

    @Test
    void recoverBankReviewFromCommittedSynonyms(@TempDir Path root) throws IOException {
        var fixture = setupBatch(root);
        var batch = fixture.batch();
        var storage = fixture.storage();
        loadDataset("sql/account/account-listener.sql");
        var bank = Mockito.mock(ImporterProvider.class);
        Mockito.when(batch.getConfig().getType()).thenReturn("Bank");
        Mockito.when(bank.getImporterType()).thenReturn("Bank");
        Mockito.doAnswer(call -> {
                    TransactionConsumer consumer = call.getArgument(0);
                    consumer.accept(bankRow(1, "Shop", "NL01BANK1234567890"));
                    consumer.accept(bankRow(2, "Cafe", "NL02BANK1111111111"));
                    return null;
                })
                .when(bank)
                .readTransactions(Mockito.any(), Mockito.any(), Mockito.eq(batch));
        List<ImporterProvider<?>> providers = List.of(bank);
        var process = new ImportProcess(accountProvider, batch, storage, objectMapper);
        process.loadContext(providers);
        process.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, false));
        process.saveContext();
        var handler = Mockito.mock(TransactionCreationHandler.class);
        process.process(providers, _ -> "EUR", handler);
        process.saveContext();

        // A CSV decision commits, but the bank job misses the notification.
        var csv = setupBatch(Files.createDirectory(root.resolve("csv")));
        Files.writeString(
                root.resolve("csv/input"),
                "header\n"
                        + "20160531,Shop,NL01,NL01BANK1234567890,GT,Bij,5,_,Coffee\n"
                        + "20160531,Cafe,NL01,NL03BANK2222222222,GT,Bij,6,_,Tea\n");
        List<ImporterProvider<?>> csvProviders =
                List.of(new CSVImportProvider(csv.storage(), objectMapper));
        Mockito.when(csv.batch().getSlug()).thenReturn("csv");
        var upload = new ImportProcess(accountProvider, csv.batch(), csv.storage(), objectMapper);
        upload.loadContext(csvProviders);
        upload.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, false));
        upload.saveContext();
        upload.process(csvProviders, _ -> "EUR", handler);
        var pending = new ArrayList<>(process.reviewTasks(_ -> "Checking"));
        pending.addAll(upload.reviewTasks(_ -> "Checking"));
        var combined = AccountReview.combine(pending);
        Assertions.assertThat(combined.affectedTransactions()).isEqualTo(4);
        Assertions.assertThat(combined.decisions()).hasSize(3);
        Assertions.assertThat(combined.decisions().getFirst().tasks())
                .containsExactly(
                        new AccountReview.Reference("batch", "Shop"),
                        new AccountReview.Reference("csv", "Shop"));

        upload.completeTask("Shop", new AccountMapping("Shop", 3L));
        upload.completeTask("Cafe", new AccountMapping("Cafe", 3L));
        upload.saveContext();

        var restarted = new ImportProcess(accountProvider, batch, storage, objectMapper);
        Assertions.assertThat(restarted.recheckMappings("Unrelated")).isFalse();
        Assertions.assertThat(restarted.recheckMappings(null)).isTrue();
        restarted.saveContext();
        Assertions.assertThat(restarted.summarize())
                .isEqualTo(new ImportSummary(ImportSummary.Status.REVIEW, 1L, 1, 1));
        Assertions.assertThat(restarted.recheckMappings(null)).isFalse();
        Mockito.verifyNoInteractions(handler);

        restarted.completeTask("Cafe", new AccountMapping("Cafe", 2L));
        var saved = accountProvider.lookupSynonyms(List.of("Cafe")).get("Cafe");
        Assertions.assertThat(saved.account().getId()).isEqualTo(3L);
        Assertions.assertThat(saved.sourceIban()).isEqualTo("NL03BANK2222222222");
        restarted.saveContext();
        Assertions.assertThat(restarted.summarize().status())
                .isEqualTo(ImportSummary.Status.IMPORTING);
        Assertions.assertThat(restarted.recheckMappings(null)).isFalse();
        try (var links = Mockito.mockStatic(LinkTransactionCommand.class)) {
            restarted.process(providers, _ -> "EUR", handler);
            restarted.process(providers, _ -> "EUR", handler);
        }
        Mockito.verify(handler, Mockito.times(2)).handleCreatedEvent(Mockito.any());
        Mockito.verify(bank).readTransactions(Mockito.any(), Mockito.any(), Mockito.eq(batch));
    }

    @Test
    void reuseSavedPreferencesWithoutFileSetup(@TempDir Path root) throws IOException {
        var fixture = setupBatch(root);
        var batch = fixture.batch();
        var storage = fixture.storage();
        Mockito.when(batch.getConfig().getType()).thenReturn("Bank");
        Files.writeString(root.resolve("config"), """
                {"accountId": 7, "applyRules": true}
                """);
        var target = Mockito.mock(Account.class);
        Mockito.when(target.isManaged()).thenReturn(true);
        var accounts = Mockito.mock(AccountProvider.class);
        Mockito.when(accounts.lookup(7L)).thenReturn(Control.Option(target));
        Mockito.when(accounts.lookup("Shop")).thenReturn(Control.Option((Account) null));
        var bank = new BankImportProvider(storage, objectMapper) {
            @Override
            public void readTransactions(
                    TransactionConsumer consumer,
                    ImporterConfiguration configuration,
                    BatchImport job) {
                consumer.accept(bankRow(1, "Shop", null));
            }
        };
        var preferences = bank.loadConfiguration(batch.getConfig());
        Assertions.assertThat(preferences.generateAccounts()).isFalse();
        Assertions.assertThat(preferences.applyRules()).isTrue();
        List<ImporterProvider<?>> providers = List.of(bank);
        for (String slug : List.of("first", "second")) {
            Mockito.when(batch.getSlug()).thenReturn(slug);
            var process = new ImportProcess(accounts, batch, storage, objectMapper);
            process.loadContext(providers);
            Assertions.assertThat(process.isWaiting()).isFalse();
            Assertions.assertThat(process.summarize().targetAccountId()).isEqualTo(7L);
            process.saveContext();
            var resumed = new ImportProcess(accounts, batch, storage, objectMapper);
            resumed.loadContext(providers);
            try (var creation = Mockito.mockStatic(Account.class)) {
                resumed.process(
                        providers, _ -> "USD", Mockito.mock(TransactionCreationHandler.class));
                creation.verifyNoInteractions();
            }
            Assertions.assertThat(resumed.summarize().status())
                    .isEqualTo(ImportSummary.Status.REVIEW);
            Assertions.assertThat(
                            resumed.computeUserTasks(_ -> "Checking").getFirst().type())
                    .isEqualTo("account-mapping");
        }
    }

    @Test
    void autoCreateOnlyUnambiguousAccountsInTargetCurrency(@TempDir Path root) throws IOException {
        var fixture = setupBatch(root);
        Files.writeString(
                root.resolve("input"),
                "header\n"
                        + "20160531,Shop,NL01,NL02,GT,Af,5,_,Payment\n"
                        + "20160531,Employer,NL01,NL03,GT,Bij,5,_,Income\n"
                        + "20160531,Mixed,NL01,NL04,GT,Bij,5,_,Refund\n"
                        + "20160531,Mixed,NL01,NL04,GT,Af,5,_,Payment\n");
        var accounts = Mockito.mock(AccountProvider.class);
        var created = Mockito.mock(Account.class);
        Mockito.when(created.getId()).thenReturn(3L);
        Mockito.when(accounts.lookup("Shop"))
                .thenReturn(Control.Option((Account) null))
                .thenReturn(Control.Option(created));
        Mockito.when(accounts.lookup("Employer"))
                .thenReturn(Control.Option((Account) null))
                .thenReturn(Control.Option(created));
        Mockito.when(accounts.lookup("Mixed")).thenReturn(Control.Option((Account) null));
        var process = new ImportProcess(accounts, fixture.batch(), fixture.storage(), objectMapper);
        List<ImporterProvider<?>> providers =
                List.of(new CSVImportProvider(fixture.storage(), objectMapper));
        process.loadContext(providers);
        process.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, true));
        process.saveContext();
        try (var creation = Mockito.mockStatic(Account.class)) {
            process.process(providers, _ -> "USD", Mockito.mock(TransactionCreationHandler.class));
            creation.verify(() -> Account.create(null, "Shop", "USD", "creditor"));
            creation.verify(() -> Account.create(null, "Employer", "USD", "debtor"));
            creation.verifyNoMoreInteractions();
        }
        Assertions.assertThat(process.summarize().pendingDecisions()).isEqualTo(1);
        Assertions.assertThat(
                        process.computeUserTasks(_ -> "Checking").getFirst().id())
                .isEqualTo("Mixed");
    }

    @Test
    void reviewUnknownCurrencyEvenWhenCreationEnabled(@TempDir Path root) throws IOException {
        var fixture = setupBatch(root);
        Files.writeString(
                root.resolve("input"), "header\n20160531,Shop,NL01,NL02,GT,Af,5,_,Payment\n");
        var accounts = Mockito.mock(AccountProvider.class);
        Mockito.when(accounts.lookup("Shop")).thenReturn(Control.Option((Account) null));
        var process = new ImportProcess(accounts, fixture.batch(), fixture.storage(), objectMapper);
        List<ImporterProvider<?>> providers =
                List.of(new CSVImportProvider(fixture.storage(), objectMapper));
        process.loadContext(providers);
        process.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, true));
        process.saveContext();
        try (var creation = Mockito.mockStatic(Account.class)) {
            process.process(providers, _ -> "XXX", Mockito.mock(TransactionCreationHandler.class));
            creation.verifyNoInteractions();
        }
        Assertions.assertThat(process.summarize().status()).isEqualTo(ImportSummary.Status.REVIEW);
    }

    private TransactionDTO bankRow(long row, String name, String iban) {
        return new TransactionDTO(
                BigDecimal.ONE,
                null,
                row,
                TransactionType.DEBIT,
                "Example",
                LocalDate.of(2026, 12, 1),
                null,
                null,
                iban,
                name,
                null,
                null,
                List.of(),
                null);
    }

    @Test
    void exposesCorrectType() {
        Assertions.assertThat(csvImportProvider.getImporterType()).isEqualTo("CSVImportProvider");
    }

    private CSVConfiguration createCSVConfiguration() throws IOException {
        return objectMapper.readValue(
                getClass().getResourceAsStream("/exporter/configuration/valid-config.json"),
                CSVConfiguration.class);
    }
}
