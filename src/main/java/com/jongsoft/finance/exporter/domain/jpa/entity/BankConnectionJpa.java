package com.jongsoft.finance.exporter.domain.jpa.entity;

import com.jongsoft.finance.core.domain.jpa.entity.UserAccountJpa;
import com.jongsoft.finance.core.value.WithId;
import com.jongsoft.finance.exporter.types.BankConnectionState;

import jakarta.persistence.*;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "bank_connection")
public class BankConnectionJpa implements WithId {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    private UserAccountJpa user;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    private UUID credentialRef;

    @Enumerated(EnumType.STRING)
    private BankConnectionState accessState;

    private Instant expiresAt;
    private long generation;

    @OneToMany(
            mappedBy = "connection",
            cascade = {CascadeType.PERSIST, CascadeType.REMOVE})
    private List<BankLinkJpa> links = new ArrayList<>();

    protected BankConnectionJpa() {}

    private BankConnectionJpa(UserAccountJpa user, UUID credentialRef, Instant expiresAt) {
        this.user = user;
        this.credentialRef = credentialRef;
        this.expiresAt = expiresAt;

        accessState = BankConnectionState.ACTIVE;
        generation = 1;
    }

    @Override
    public Long getId() {
        return id;
    }

    public BankConnectionState getAccessState() {
        return accessState;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public List<BankLinkJpa> getLinks() {
        return links;
    }

    public long getGeneration() {
        return generation;
    }

    public UUID getCredentialRef() {
        return credentialRef;
    }

    UserAccountJpa getUser() {
        return user;
    }

    public static BankConnectionJpa create(
            UserAccountJpa user, UUID credentialRef, Instant expiresAt) {
        return new BankConnectionJpa(user, credentialRef, expiresAt);
    }
}
