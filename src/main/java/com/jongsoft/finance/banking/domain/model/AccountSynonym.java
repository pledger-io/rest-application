package com.jongsoft.finance.banking.domain.model;

/// The source IBAN identifies the counterparty even when the ledger account has no IBAN.
public record AccountSynonym(Account account, String sourceIban) {}
