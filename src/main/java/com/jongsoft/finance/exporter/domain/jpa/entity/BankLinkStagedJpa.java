package com.jongsoft.finance.exporter.domain.jpa.entity;

import com.jongsoft.finance.core.value.WithId;

import jakarta.persistence.*;

@Entity
@Table(name = "bank_staged_entry")
public class BankLinkStagedJpa implements WithId {

    @Id
    private Long id;

    @ManyToOne
    private BankLinkJpa link;

    @Column
    private byte[] payload;

    protected BankLinkStagedJpa() {}

    private BankLinkStagedJpa(BankLinkJpa link, byte[] payload) {
        this.link = link;
        this.payload = payload;
    }

    @Override
    public Long getId() {
        return id;
    }

    public byte[] getPayload() {
        return payload;
    }

    public static BankLinkStagedJpa create(BankLinkJpa link, byte[] payload) {
        return new BankLinkStagedJpa(link, payload);
    }
}
