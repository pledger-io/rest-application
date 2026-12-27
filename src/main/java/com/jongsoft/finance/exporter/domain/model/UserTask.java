package com.jongsoft.finance.exporter.domain.model;

import com.jongsoft.finance.core.domain.model.ProcessVariable;

import io.micronaut.serde.annotation.Serdeable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Serdeable
public record UserTask(String id, String type, ProcessVariable properties, Review review) {
    public UserTask(String id, String type, ProcessVariable properties) {
        this(id, type, properties, null);
    }

    @Serdeable
    public record Review(
            String maskedIdentifier, Integer affectedTransactions, List<Example> examples) {
        public static final int EXAMPLE_LIMIT = 3;
    }

    @Serdeable
    public record Example(
            LocalDate date,
            BigDecimal amount,
            String currency,
            String description,
            long targetAccountId,
            String targetAccountName) {}
}
