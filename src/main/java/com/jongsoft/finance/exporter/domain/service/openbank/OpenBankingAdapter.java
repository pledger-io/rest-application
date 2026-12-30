package com.jongsoft.finance.exporter.domain.service.openbank;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.adapter.api.TransactionAi;
import com.jongsoft.finance.banking.types.TransactionType;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.exporter.adapter.api.RemoteBankAccess;
import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.finance.exporter.domain.model.BankConnectionGrant;
import com.jongsoft.finance.exporter.domain.model.RemoteBankSource;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.lang.Control;

import io.micronaut.context.annotation.Requires;
import io.openbanking.OpenBankingClient;
import io.openbanking.Transaction;
import io.openbanking.TransactionQuery;

import jakarta.annotation.PostConstruct;
import jakarta.inject.Singleton;

import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Singleton
@Requires(property = "openbanking.enabled")
class OpenBankingAdapter implements RemoteBankAccess {
    private static final int DEFAULT_LOOKBACK_WINDOW = 90;
    private static final int DEFAULT_FETCH_WINDOWS = 30;

    private final Logger logger = org.slf4j.LoggerFactory.getLogger(OpenBankingAdapter.class);
    private final StorageService storageService;
    private final TransactionAi transactionAi;

    OpenBankingAdapter(StorageService storageService, TransactionAi transactionAi) {
        this.storageService = storageService;
        this.transactionAi = transactionAi;
    }

    @PostConstruct
    void initialize() throws IOException {
        if (!Files.exists(storageService.getUploadPath().resolve("open-banking"))) {
            Files.createDirectory(storageService.getUploadPath().resolve("open-banking"));
        }
    }

    @Override
    public BankConnectionGrant discover(String owner) {
        OpenBankingClient client = createClientForUser(owner);

        List<RemoteBankSource> accounts = client.getAccounts().stream()
                .map(account -> new RemoteBankSource(
                        account.id(),
                        "••••" + account.iban().substring(account.iban().length() - 4),
                        account.currency()))
                .toList();

        // Open banking does not have grants with expire dates so set to 50 years from now
        Instant expiresDate = ZonedDateTime.now().plusYears(50).toInstant();

        return new BankConnectionGrant(owner, UUID.randomUUID(), expiresDate, accounts);
    }

    @Override
    public BankConnectionGrant renew(String owner, UUID credentialRef) {
        // renew not supported for Open Banking
        return discover(owner);
    }

    @Override
    public BankConnectionGrant rotate(String owner, UUID credentialRef) {
        // rotate not supported for Open Banking
        return discover(owner);
    }

    @Override
    public void setup(String owner, byte[] configuration) {
        try {
            String fileToken = storageService.store(configuration);
            Files.move(
                    storageService.getUploadPath().resolve(fileToken),
                    storageService.getUploadPath().resolve("open-banking/" + owner + ".config"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            logger.warn("Failed to create the configuration file for user {}.", owner, e);
            throw StatusException.internalError("Failed to create the configuration file");
        }
    }

    public List<TransactionDTO> transactions(String owner, BankConnection.Link bankLink) {
        OpenBankingClient client = createClientForUser(owner);

        LocalDate startDate = Control.Option(bankLink.progress())
                .map(BankConnection.Progress::lastCollected)
                .getOrSupply(() -> LocalDate.now().minusDays(DEFAULT_LOOKBACK_WINDOW));
        if (startDate.isAfter(LocalDate.now())) {
            logger.info(
                    "Skipping remote bank sync for {}, already up to date",
                    bankLink.source().maskedNumber());
            return List.of();
        }

        LocalDate endDate = startDate.plusDays(DEFAULT_FETCH_WINDOWS);
        if (endDate.isAfter(LocalDate.now())) {
            endDate = LocalDate.now();
        }

        TransactionQuery query =
                TransactionQuery.none().withFrom(startDate.toString()).withTo(endDate.toString());
        bankLink.update(endDate);

        return client.getTransactions(bankLink.source().id(), query).items().stream()
                .map(this::convert)
                .filter(Objects::nonNull)
                .toList();
    }

    private OpenBankingClient createClientForUser(String owner) {
        if (!Files.exists(
                storageService.getUploadPath().resolve("open-banking/" + owner + ".config"))) {
            throw StatusException.unavailable("No configuration file found for user");
        }

        return storageService
                .read("open-banking/" + owner + ".config")
                .map(config -> OpenBankingClient.fromCredentials(new String(config)))
                .getOrThrow(() -> StatusException.internalError(
                        "The open banking client could not be created"));
    }

    private TransactionDTO convert(Transaction transaction) {
        TransactionType type = TransactionType.DEBIT;
        if (transaction.creditDebitIndicator().startsWith("DBIT")) {
            type = TransactionType.CREDIT;
        }

        String description = Optional.ofNullable(transaction.note())
                .orElseGet(transaction::remittanceInformation);
        String opposingName = type == TransactionType.CREDIT
                ? transaction.creditorName()
                : transaction.debtorName();
        if (opposingName == null) {
            logger.warn("No opposing name found for transaction {}", transaction);
            opposingName = "Unknown banking " + transaction.id();
        }

        return new TransactionDTO(
                transaction.amount(),
                null,
                0,
                type,
                transactionAi.humanizeTransactionDescription(description),
                convert(transaction.transactionDate()),
                convert(transaction.valueDate()),
                convert(transaction.bookingDate()),
                type == TransactionType.CREDIT
                        ? transaction.creditorIban()
                        : transaction.debtorIban(),
                opposingName,
                null,
                null,
                List.of(),
                transaction.id());
    }

    private LocalDate convert(String date) {
        if (date == null) {
            return null;
        }
        return LocalDate.parse(date);
    }
}
