package com.jongsoft.finance.exporter.domain.jpa;

import com.jongsoft.finance.core.domain.AuthenticationFacade;
import com.jongsoft.finance.core.domain.ResultPage;
import com.jongsoft.finance.core.domain.jpa.query.ReactiveEntityManager;
import com.jongsoft.finance.exporter.adapter.api.BankConnectionProvider;
import com.jongsoft.finance.exporter.domain.jpa.entity.BankConnectionJpa;
import com.jongsoft.finance.exporter.domain.jpa.entity.BankLinkStagedJpa;
import com.jongsoft.finance.exporter.domain.model.BankConnection;
import com.jongsoft.finance.exporter.domain.model.RemoteBankSource;
import com.jongsoft.lang.API;
import com.jongsoft.lang.Control;
import com.jongsoft.lang.collection.tuple.Pair;
import com.jongsoft.lang.control.Optional;

import io.micronaut.transaction.annotation.ReadOnly;

import jakarta.inject.Singleton;

import java.util.List;
import java.util.UUID;

@ReadOnly
@Singleton
class BankConnectionProviderJpa implements BankConnectionProvider {
    private final ReactiveEntityManager entityManager;
    private final AuthenticationFacade authentication;

    BankConnectionProviderJpa(
            ReactiveEntityManager entityManager, AuthenticationFacade authentication) {
        this.entityManager = entityManager;
        this.authentication = authentication;
    }

    @Override
    public List<BankConnection> lookup() {
        return entityManager
                .from(BankConnectionJpa.class)
                .fieldEq("user.username", authentication.authenticated())
                .orderBy("id", true)
                .stream()
                .map(this::toModel)
                .toList();
    }

    @Override
    public Optional<BankConnection> lookup(UUID id) {
        return entityManager
                .from(BankConnectionJpa.class)
                .fieldEq("user", entityManager.currentUser())
                .fieldEq("credentialRef", id)
                .singleResult()
                .map(this::toModel);
    }

    @Override
    public Optional<BankConnection> lookup(Long id) {
        return entityManager
                .from(BankConnectionJpa.class)
                .fieldEq("user", entityManager.currentUser())
                .fieldEq("id", id)
                .singleResult()
                .map(this::toModel);
    }

    @Override
    public ResultPage<Pair<Long, byte[]>> findStagedTransactions(
            long linkedBankAccountId, int skip, int limit) {
        return entityManager
                .from(BankLinkStagedJpa.class)
                .fieldEq("link.id", linkedBankAccountId)
                .fieldEq("link.user", entityManager.currentUser())
                .fieldNull("processedAt")
                .orderBy("collectedAt", true)
                .limit(limit)
                .skip(skip)
                .paged()
                .map(stagedEntry -> API.Tuple(stagedEntry.getId(), stagedEntry.getPayload()));
    }

    private BankConnection toModel(BankConnectionJpa entity) {
        return new BankConnection(
                entity.getId(),
                entity.getCredentialRef(),
                entity.getAccessState(),
                entity.getExpiresAt(),
                entity.getGeneration(),
                entity.getLinks().stream()
                        .map(e -> new BankConnection.Link(
                                e.getId(),
                                new RemoteBankSource(
                                        e.getSourceId(),
                                        e.getMaskedNumber(),
                                        e.getCurrency().getCode()),
                                e.getStartDate(),
                                new BankConnection.Preferences(
                                        e.getAccount().getId(),
                                        e.isApplyRules(),
                                        e.isGenerateAccounts()),
                                e.getBacklog(),
                                Control.Option(e.getProgress())
                                        .map(c -> new BankConnection.Progress(
                                                c.checkedAt(), c.lastCollected()))
                                        .getOrSupply(() -> null)))
                        .toList());
    }
}
