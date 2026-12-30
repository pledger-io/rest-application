package com.jongsoft.finance.exporter.domain.service.remotebank;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.core.adapter.api.UserProvider;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;
import com.jongsoft.finance.core.domain.model.UserAccount;
import com.jongsoft.finance.exporter.adapter.api.BankConnectionProvider;
import com.jongsoft.finance.exporter.adapter.api.ImportConfigurationProvider;
import com.jongsoft.finance.exporter.adapter.api.ImportProvider;
import com.jongsoft.finance.exporter.domain.commands.ProcessBankData;
import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.BatchImportConfig;
import com.jongsoft.finance.exporter.types.BankConnectionState;
import com.jongsoft.lang.Control;
import com.jongsoft.lang.control.Try;

import io.micronaut.runtime.event.annotation.EventListener;
import io.micronaut.scheduling.annotation.Scheduled;
import io.micronaut.serde.ObjectMapper;

import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

@Singleton
class RemoteBankImportSchedule {
    private final Logger logger = LoggerFactory.getLogger(RemoteBankImportSchedule.class);

    private final UserProvider userProvider;
    private final ObjectMapper objectMapper;
    private final StorageService storageService;
    private final BankConnectionProvider bankConnectionProvider;

    private final ImportConfigurationProvider importConfigurationProvider;
    private final ImportProvider importProvider;

    RemoteBankImportSchedule(
            UserProvider userProvider,
            ObjectMapper objectMapper,
            StorageService storageService,
            BankConnectionProvider bankConnectionProvider,
            ImportConfigurationProvider importConfigurationProvider,
            ImportProvider importProvider) {
        this.userProvider = userProvider;
        this.objectMapper = objectMapper;
        this.storageService = storageService;
        this.bankConnectionProvider = bankConnectionProvider;
        this.importConfigurationProvider = importConfigurationProvider;
        this.importProvider = importProvider;
    }

    @EventListener
    void handleProcessBankData(ProcessBankData event) {
        process();
    }

    @Scheduled(cron = "${application.schedules.importer.import-runs.cron}", scheduler = "importer")
    void process() {
        for (UserAccount user : userProvider.lookup()) {
            InternalAuthenticationEvent.authenticate(user.getUsername().email());
            for (BankConnection connection : bankConnectionProvider.lookup()) {
                if (connection.status() != BankConnectionState.ACTIVE) {
                    continue;
                }

                for (BankConnection.Link remoteBankLink : connection.getLinks()) {
                    if (remoteBankLink.backlog() == 0) {
                        continue;
                    }

                    createBatchJobFor(
                            remoteBankLink.source().maskedNumber(),
                            connection.getId(),
                            remoteBankLink.id());
                }
            }
        }
    }

    private void createBatchJobFor(String accountName, long bankConnectionId, long remoteLinkId) {
        BatchImportConfig relevantConfig =
                locateRelevantConfiguration(accountName, bankConnectionId, remoteLinkId);
        if (relevantConfig == null) {
            logger.debug("Assuming fresh remote bank link for {}, skipping for now.", remoteLinkId);
            return;
        }

        if (importProvider.lookupActiveForConfig(relevantConfig.getId()).isEmpty()) {
            BatchImport.create(relevantConfig, "remote-bank-connection");
        }
    }

    private BatchImportConfig locateRelevantConfiguration(
            String accountName, long bankConnectionId, long remoteLinkId) {
        for (BatchImportConfig config : importConfigurationProvider.lookup()) {
            if (!config.getType().equals(RemoteBankImportProvider.class.getSimpleName())) {
                continue;
            }

            var importConfig = storageService
                    .read(config.getFileCode())
                    .map(bytes -> Control.Try(
                            () -> objectMapper.readValue(bytes, RemoteBankConfiguration.class)))
                    .filter(Try::isSuccess)
                    .map(Try::get)
                    .getOrThrow(() -> StatusException.internalError(
                            "Could not load the remote bank configuration."));

            if (importConfig != null
                    && importConfig.bankConnectionId() == bankConnectionId
                    && importConfig.bankLinkId() == remoteLinkId) {
                return config;
            }
        }

        try {
            String fileToken = storageService.store(objectMapper.writeValueAsBytes(
                    new RemoteBankConfiguration(bankConnectionId, remoteLinkId)));
            BatchImportConfig.create(
                    RemoteBankImportProvider.class.getSimpleName(), accountName, fileToken);
            return null;
        } catch (IOException e) {
            logger.warn(
                    "Failed to persist a new import configuration for remote link {}.",
                    remoteLinkId,
                    e);
            throw StatusException.internalError(
                    "Failed to store remote bank importer configuration");
        }
    }
}
