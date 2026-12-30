package com.jongsoft.finance.exporter.domain.service.openbank;

import com.jongsoft.finance.StatusException;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Singleton
@Requires(property = "openbanking.enabled")
class OpenBankingAdapter implements RemoteBankAccess {
    private static final Duration DEFAULT_LOOKBACK_WINDOW = Duration.ofDays(30);
    private static final int DEFAULT_FETCH_WINDOWS = 3;

    private final Logger logger = org.slf4j.LoggerFactory.getLogger(OpenBankingAdapter.class);
    private final StorageService storageService;

    OpenBankingAdapter(StorageService storageService) {
        this.storageService = storageService;
    }

    @PostConstruct
    void initialize() throws IOException {
        Files.createDirectory(storageService.getUploadPath().resolve("open-banking"));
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

        return new BankConnectionGrant(owner, UUID.randomUUID(), Instant.MAX, accounts);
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

        LocalDate startDate = Control.Option(bankLink.progress().lastCollected())
                .getOrSupply(() -> LocalDate.now().minus(DEFAULT_LOOKBACK_WINDOW));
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

        return client.getTransactions(bankLink.source().id(), query).items().stream()
                .map(this::convert)
                .toList();
    }

    private OpenBankingClient createClientForUser(String owner) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    private TransactionDTO convert(Transaction transaction) {
        TransactionType type = TransactionType.DEBIT;
        if (transaction.creditDebitIndicator().startsWith("CRDT")) {
            type = TransactionType.CREDIT;
        }

        return new TransactionDTO(
                transaction.amount(),
                null,
                0,
                type,
                transaction.note(),
                convert(transaction.transactionDate()),
                convert(transaction.valueDate()),
                convert(transaction.bookingDate()),
                type == TransactionType.CREDIT
                        ? transaction.creditorIban()
                        : transaction.debtorIban(),
                type == TransactionType.CREDIT
                        ? transaction.creditorName()
                        : transaction.debtorName(),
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
