package com.jongsoft.finance.exporter.domain.service.openbank;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.core.adapter.api.UserProvider;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;
import com.jongsoft.finance.core.domain.model.UserAccount;
import com.jongsoft.finance.exporter.adapter.api.BankConnectionProvider;
import com.jongsoft.finance.exporter.domain.commands.BankDataStaged;
import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;
import com.jongsoft.finance.exporter.types.BankConnectionState;
import com.jongsoft.lang.Control;

import io.micronaut.context.annotation.Requires;
import io.micronaut.scheduling.annotation.Scheduled;
import io.micronaut.serde.ObjectMapper;

import jakarta.inject.Singleton;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Singleton
@Requires(property = "openbanking.enabled")
class BankCollectionSchedule {
    private final UserProvider users;
    private final BankConnectionProvider connections;
    private final OpenBankingAdapter access;
    private final ObjectMapper objectMapper;

    BankCollectionSchedule(
            UserProvider users,
            BankConnectionProvider connections,
            OpenBankingAdapter access,
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.users = users;
        this.connections = connections;
        this.access = access;
    }

    @Scheduled(cron = "${application.schedules.importer.openbank.cron}", scheduler = "importer")
    void execute() {
        for (UserAccount user : users.lookup()) {
            InternalAuthenticationEvent.authenticate(user.getUsername().email());

            for (BankConnection connection : connections.lookup()) {
                if (connection.status() != BankConnectionState.ACTIVE) {
                    continue;
                }

                // todo: in the future filter based on the type of remote bank connection (only
                // process OpenBank)

                connection.getLinks().stream()
                        .filter(link -> link.progress().lastCollected().isBefore(LocalDate.now()))
                        .forEach(link -> collectForAccount(user.getUsername().email(), link));
            }
        }
    }

    private void collectForAccount(String user, BankConnection.Link link) {
        UUID collectionId = UUID.randomUUID();
        List<TransactionDTO> fetchedTransactions = access.transactions(user, link);

        for (TransactionDTO transaction : fetchedTransactions) {
            boolean success = Control.Try(() -> BankDataStaged.bankDataStaged(
                            collectionId, link.id(), objectMapper.writeValueAsBytes(transaction)))
                    .isFailure();

            if (!success) {
                throw StatusException.internalError(
                        "Could not stage transaction " + transaction.externalId());
            }
        }
    }
}
