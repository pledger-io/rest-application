package com.jongsoft.finance.exporter.domain.jpa.entity;

import com.jongsoft.finance.core.value.WithId;

import jakarta.persistence.*;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "bank_staged_entry")
public class BankLinkStagedJpa implements WithId {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    private BankLinkJpa link;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    private UUID collectionId;

    private String remoteTransactionId;

    private Instant collectedAt;

    private Instant processedAt;

    @Column
    private byte[] payload;

    protected BankLinkStagedJpa() {}

    private BankLinkStagedJpa(
            BankLinkJpa link, UUID collectionId, String remoteTransactionId, byte[] payload) {
        this.link = link;
        this.collectionId = collectionId;
        this.remoteTransactionId = remoteTransactionId;
        this.payload = payload;
        this.collectedAt = Instant.now();
    }

    @PrePersist
    void preCreate() {
        if (collectedAt == null) {
            collectedAt = Instant.now();
        }
    }

    @Override
    public Long getId() {
        return id;
    }

    public byte[] getPayload() {
        return payload;
    }

    public static BankLinkStagedJpa create(
            BankLinkJpa link, UUID revision, String remoteTransactionId, byte[] payload) {
        return new BankLinkStagedJpa(link, revision, remoteTransactionId, payload);
    }
}
