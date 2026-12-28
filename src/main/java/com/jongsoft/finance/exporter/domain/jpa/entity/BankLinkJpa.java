package com.jongsoft.finance.exporter.domain.jpa.entity;

import com.jongsoft.finance.banking.domain.jpa.entity.AccountJpa;
import com.jongsoft.finance.core.domain.jpa.entity.CurrencyJpa;
import com.jongsoft.finance.core.domain.jpa.entity.UserAccountJpa;
import com.jongsoft.finance.core.value.WithId;

import jakarta.persistence.*;

import org.hibernate.annotations.Formula;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "bank_account_link")
public class BankLinkJpa implements WithId {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    private BankConnectionJpa connection;

    @ManyToOne
    private UserAccountJpa user;

    @ManyToOne
    private AccountJpa account;

    @ManyToOne
    private CurrencyJpa currency;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    private UUID sourceId;

    private String maskedNumber;
    private LocalDate startDate;
    private boolean applyRules;
    private boolean generateAccounts;

    @Formula("(select count(*) from bank_staged_entry s where s.link_id = id)")
    private long backlog;

    protected BankLinkJpa() {}

    BankLinkJpa(
            BankConnectionJpa connection,
            UserAccountJpa user,
            UUID sourceId,
            String maskedNumber,
            AccountJpa target,
            LocalDate startDate,
            boolean generateAccounts,
            boolean applyRules) {
        this.connection = connection;
        this.user = user;
        this.sourceId = sourceId;
        this.account = target;
        this.currency = target.getCurrency();
        this.startDate = startDate;
        this.generateAccounts = generateAccounts;
        this.applyRules = applyRules;
        this.maskedNumber = maskedNumber;
    }

    @Override
    public Long getId() {
        return id;
    }

    public CurrencyJpa getCurrency() {
        return currency;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public String getMaskedNumber() {
        return maskedNumber;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public AccountJpa getAccount() {
        return account;
    }

    public boolean isApplyRules() {
        return applyRules;
    }

    public boolean isGenerateAccounts() {
        return generateAccounts;
    }

    public long getBacklog() {
        return backlog;
    }

    public static BankLinkJpa create(
            BankConnectionJpa connection,
            AccountJpa account,
            UUID sourceId,
            String maskedNumber,
            LocalDate startDate,
            boolean generateAccounts,
            boolean applyRules) {
        return new BankLinkJpa(
                connection,
                connection.getUser(),
                sourceId,
                maskedNumber,
                account,
                startDate,
                generateAccounts,
                applyRules);
    }
}
