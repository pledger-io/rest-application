package com.jongsoft.finance.exporter.adapter.rest;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.core.domain.AuthenticationFacade;
import com.jongsoft.finance.exporter.adapter.api.BankConnectionProvider;
import com.jongsoft.finance.exporter.adapter.api.RemoteBankAccess;
import com.jongsoft.finance.exporter.domain.commands.FetchBankData;
import com.jongsoft.finance.exporter.domain.commands.ProcessBankData;
import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.finance.exporter.domain.model.BankConnectionGrant;
import com.jongsoft.finance.exporter.types.BankConnectionState;
import com.jongsoft.finance.rest.BankConnectionApi;
import com.jongsoft.finance.rest.model.*;

import io.micronaut.context.BeanProvider;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.multipart.CompletedFileUpload;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Controller
class BankConnectionController implements BankConnectionApi {

    private final Logger logger;
    private final AuthenticationFacade authenticationFacade;
    private final BeanProvider<RemoteBankAccess> remoteBankAccess;
    private final BankConnectionProvider bankConnectionProvider;

    BankConnectionController(
            AuthenticationFacade authenticationFacade,
            BeanProvider<RemoteBankAccess> remoteBankAccess,
            BankConnectionProvider bankConnectionProvider) {
        this.authenticationFacade = authenticationFacade;
        this.remoteBankAccess = remoteBankAccess;
        this.bankConnectionProvider = bankConnectionProvider;
        logger = LoggerFactory.getLogger(BankConnectionController.class);
    }

    @Override
    public List<BankAccountChoice> discoverBankAccounts() {
        logger.info("Discovering bank accounts");
        BankConnectionGrant grant = requireRemoteBankAccess()
                .discover(authenticationFacade.authenticated())
                .forOwner(authenticationFacade.authenticated());

        return grant.accounts().stream()
                .map(source -> new BankAccountChoice(
                        source.id(), source.maskedNumber(), source.currency()))
                .toList();
    }

    @Override
    public HttpResponse<RefreshBankData200Response> setupBankConnection(
            String remoteBankType, CompletedFileUpload upload) {
        logger.info("Setting up bank connection for remote bank type {}", remoteBankType);

        try {
            requireRemoteBankAccess()
                    .setup(authenticationFacade.authenticated(), upload.getBytes());

            return HttpResponse.created(new RefreshBankData200Response("success"));
        } catch (IOException e) {
            logger.error("Failed to setup bank connection", e);
            return HttpResponse.serverError();
        }
    }

    @Override
    public RefreshBankData200Response refreshBankData() {
        logger.info("Refreshing bank data");
        ProcessBankData.processBankData();
        return new RefreshBankData200Response("success");
    }

    @Override
    public RefreshBankData200Response refreshBankConnectionData(Long connectionId) {
        logger.info("Refreshing bank connection data");
        FetchBankData.fetchBankData(connectionId);
        return new RefreshBankData200Response("success");
    }

    @Override
    public HttpResponse<BankConnectionResponse> createBankConnection(
            CreateBankConnectionRequest request) {
        BankConnectionGrant grant = requireRemoteBankAccess()
                .discover(authenticationFacade.authenticated())
                .forOwner(authenticationFacade.authenticated());
        List<BankConnection.Link> bankLinks = new ArrayList<>();
        for (BankLinkSelection requestedLink : request.getLinks()) {
            BankConnection.Link link = new BankConnection.Link(
                    null,
                    grant.source(requestedLink.getSourceId()),
                    requestedLink.getStartDate(),
                    new BankConnection.Preferences(
                            requestedLink.getAccountId(),
                            Boolean.TRUE.equals(requestedLink.getApplyRules()),
                            Boolean.TRUE.equals(requestedLink.getGenerateAccounts())),
                    0);
            bankLinks.add(link);
        }

        BankConnection.create(grant.credentialRef(), grant.expiresAt(), bankLinks);

        return bankConnectionProvider
                .lookup(grant.credentialRef())
                .map(this::response)
                .map(HttpResponse::created)
                .getOrSupply(HttpResponse::serverError);
    }

    @Override
    public List<BankConnectionResponse> listBankConnections() {
        return bankConnectionProvider.lookup().stream().map(this::response).toList();
    }

    @Override
    public BankConnectionResponse getBankConnection(Long connectionId) {
        return bankConnectionProvider
                .lookup(connectionId)
                .map(this::response)
                .getOrThrow(() -> StatusException.notFound("No bank connection found."));
    }

    @Override
    public BankConnectionResponse renewBankConsent(Long connectionId) {
        BankConnection connection = bankConnectionProvider
                .lookup(connectionId)
                .getOrThrow(() -> StatusException.notFound("No bank connection found."));
        if (connection.status() == BankConnectionState.DISCONNECTING) {
            throw StatusException.conflict("Bank connection is disconnecting.");
        }

        BankConnectionGrant grant = requireRemoteBankAccess()
                .renew(authenticationFacade.authenticated(), connection.getCredentialRef())
                .forOwner(authenticationFacade.authenticated());
        connection.renew(grant.expiresAt());

        return response(connection);
    }

    @Override
    public BankConnectionResponse rotateBankCredentials(Long connectionId) {
        BankConnection connection = bankConnectionProvider
                .lookup(connectionId)
                .getOrThrow(() -> StatusException.notFound("No bank connection found."));
        if (connection.status() == BankConnectionState.DISCONNECTING) {
            throw StatusException.conflict("Bank connection is disconnecting.");
        }

        BankConnectionGrant grant = requireRemoteBankAccess()
                .rotate(authenticationFacade.authenticated(), connection.getCredentialRef())
                .forOwner(authenticationFacade.authenticated());
        connection.rotate(grant.expiresAt());
        return response(connection);
    }

    @Override
    public HttpResponse<Void> disconnectBank(Long connectionId) {
        BankConnection connection = bankConnectionProvider
                .lookup(connectionId)
                .getOrThrow(() -> StatusException.notFound("No bank connection found."));
        if (connection.status() != BankConnectionState.ACTIVE) {
            throw StatusException.conflict("Bank connection is not active.");
        }

        connection.revoke();
        return HttpResponse.noContent();
    }

    private BankConnectionResponse response(BankConnection connection) {
        var links = connection.getLinks().stream()
                .map(link -> {
                    var response = new BankLinkResponse(
                            link.id(),
                            link.source().maskedNumber(),
                            link.source().currency(),
                            link.preferences().accountId(),
                            link.startDate(),
                            link.preferences().applyRules(),
                            link.preferences().generateAccounts(),
                            link.backlog());
                    if (link.progress() != null) {
                        response.setAvailableFrom(link.progress().lastCollected());
                        response.setCheckedAt(link.progress().checkedAt().atZone(ZoneOffset.UTC));
                    }
                    return response;
                })
                .toList();

        var response = new BankConnectionResponse(
                connection.getId(), "open-banking.io", connection.status().name(), links);
        if (connection.getExpiresAt() != null)
            response.setExpiresAt(connection.getExpiresAt().atZone(ZoneOffset.UTC));
        return response;
    }

    private RemoteBankAccess requireRemoteBankAccess() {
        if (!remoteBankAccess.isResolvable()) {
            throw StatusException.forbidden("Remote bank access is not available.");
        }
        return remoteBankAccess.get();
    }
}
