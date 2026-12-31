package com.jongsoft.finance.exporter.domain.jpa.handler;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.banking.domain.jpa.entity.AccountJpa;
import com.jongsoft.finance.core.domain.jpa.query.ReactiveEntityManager;
import com.jongsoft.finance.exporter.domain.commands.*;
import com.jongsoft.finance.exporter.domain.jpa.entity.BankConnectionEnded;
import com.jongsoft.finance.exporter.domain.jpa.entity.BankConnectionJpa;
import com.jongsoft.finance.exporter.domain.jpa.entity.BankLinkJpa;
import com.jongsoft.finance.exporter.domain.jpa.entity.BankLinkStagedJpa;

import io.micronaut.runtime.event.annotation.EventListener;

import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;

@Singleton
@Transactional
class BankConnectionHandler {

    private final Logger logger;
    private final ReactiveEntityManager entityManager;

    public BankConnectionHandler(ReactiveEntityManager entityManager) {
        this.entityManager = entityManager;
        this.logger = LoggerFactory.getLogger(BankConnectionHandler.class);
    }

    @EventListener
    void handleBankConnectionCreated(BankConnectionCreated event) {
        logger.info("[{}] - Bank connection created", event.credentialRef());

        BankConnectionJpa entity = BankConnectionJpa.create(
                entityManager.currentUser(), event.credentialRef(), event.expiresAt());
        entityManager.persist(entity);

        for (BankConnectionCreated.ConnectionLink link : event.links()) {
            BankLinkJpa bankLinkJpa = BankLinkJpa.create(
                    entity,
                    lookupAccount(link.accountId()),
                    link.sourceId(),
                    link.maskedNumber(),
                    link.startDate(),
                    link.generateAccounts(),
                    link.applyRules());
            entityManager.persist(bankLinkJpa);

            // to fix the link in the JPA cache
            entity.getLinks().add(bankLinkJpa);
        }
    }

    @EventListener
    void handleBankConnectionUpdated(BankConnectionUpdated event) {
        logger.info("[{}] - Bank connection updated", event.credentialRef());

        entityManager
                .update(BankConnectionJpa.class)
                .set("accessState", event.accessState())
                .set("expiresAt", event.expiresAt())
                .set("generation", event.generation())
                .fieldEq("user", entityManager.currentUser())
                .fieldEq("credentialRef", event.credentialRef())
                .execute();
    }

    @EventListener
    void handleBankLinkUpdated(BankLinkUpdate bankLinkUpdate) {
        logger.info(
                "[{}] - Bank link updated {}.",
                bankLinkUpdate.id(),
                bankLinkUpdate.lastCollected());
        entityManager
                .update(BankLinkJpa.class)
                .set("progress.lastCollected", bankLinkUpdate.lastCollected())
                .set("progress.checkedAt", Instant.now())
                .fieldEq("id", bankLinkUpdate.id())
                .execute();
    }

    @EventListener
    void handleBankDataStaged(BankDataStaged event) {
        logger.debug("[{}] - Bank data staged", event.bankLinkId());

        BankLinkJpa bankLinkJpa = entityManager
                .from(BankLinkJpa.class)
                .fieldEq("id", event.bankLinkId())
                .fieldEq("connection.user", entityManager.currentUser())
                .singleResult()
                .getOrThrow(() -> StatusException.notFound("No bank link found for staged data."));

        boolean alreadyIngested = entityManager
                .from(BankLinkStagedJpa.class)
                .fieldEq("link", bankLinkJpa)
                .fieldEq("remoteTransactionId", event.remoteTransactionId())
                .singleResult()
                .isPresent();

        if (!alreadyIngested) {
            BankLinkStagedJpa entity = BankLinkStagedJpa.create(
                    bankLinkJpa,
                    event.collectionId(),
                    event.remoteTransactionId(),
                    event.payload());
            entityManager.persist(entity);
        }
    }

    @EventListener
    void handleBankDataUnstaged(UnstageBankData event) {
        logger.debug("[{}] - Unstaging bank data", event.bankStageId());

        entityManager
                .update(BankLinkStagedJpa.class)
                .fieldEq("id", event.bankStageId())
                .fieldEq("link.user", entityManager.currentUser())
                .set("processedAt", Instant.now())
                .execute();
    }

    @EventListener
    void handleBankConnectionPurged(BankConnectionPurged event) {
        logger.info("[{}] - Bank connection purged", event.connectionId());

        entityManager
                .getEntityManager()
                .createQuery("""
                delete BankLinkStagedJpa where link.connection.id = :connectionId and link.connection.user = :user""")
                .setParameter("connectionId", event.connectionId())
                .setParameter("user", entityManager.currentUser())
                .executeUpdate();
    }

    @EventListener
    void handleBankConnectionEnded(BankConnectionEnded event) {
        logger.info("[{}] - Bank connection ended", event.id());

        entityManager
                .getEntityManager()
                .createQuery("""
                delete BankConnectionJpa where id = :connectionId and user = :user""")
                .setParameter("connectionId", event.id())
                .setParameter("user", entityManager.currentUser())
                .executeUpdate();
    }

    private AccountJpa lookupAccount(long accountId) {
        return entityManager.getById(AccountJpa.class, accountId);
    }
}
