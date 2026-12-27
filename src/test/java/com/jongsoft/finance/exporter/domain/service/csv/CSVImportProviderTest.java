package com.jongsoft.finance.exporter.domain.service.csv;

import com.jongsoft.finance.JpaTestSetup;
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
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.BatchImportConfig;
import com.jongsoft.finance.exporter.domain.model.ProcessConfiguration;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

class CSVImportProviderTest extends JpaTestSetup {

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
        var process = new ImportProcess(_ -> candidate, batch, storage, objectMapper);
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

        var resumed = new ImportProcess(_ -> null, batch, storage, objectMapper);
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
        var process = new ImportProcess(_ -> candidate, batch, storage, objectMapper);
        process.loadContext(providers);
        process.completeTask(
                "configuration",
                new ProcessConfiguration(createCSVConfiguration(), 1L, false, true));
        process.saveContext();
        var handler = Mockito.mock(TransactionCreationHandler.class);
        process.process(providers, _ -> "EUR", handler);
        process.saveContext();
        var resumed = new ImportProcess(_ -> null, batch, storage, objectMapper);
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
    void exposesCorrectType() {
        Assertions.assertThat(csvImportProvider.getImporterType()).isEqualTo("CSVImportProvider");
    }

    private CSVConfiguration createCSVConfiguration() throws IOException {
        return objectMapper.readValue(
                getClass().getResourceAsStream("/exporter/configuration/valid-config.json"),
                CSVConfiguration.class);
    }
}
