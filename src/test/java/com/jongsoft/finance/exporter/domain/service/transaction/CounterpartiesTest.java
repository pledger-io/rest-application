package com.jongsoft.finance.exporter.domain.service.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import com.jongsoft.finance.exporter.domain.service.TransactionDTO;

import org.junit.jupiter.api.Test;

import java.util.List;

class CounterpartiesTest {
    @Test
    void splitOldNameMappingBeforePostingAndKeepCompletedDecisions() {
        var context = new ImportContext();
        context.addMapping("Shop", 1L);
        context.addMapping("Unchanged", 2L);
        var rows = List.of(row(1, "NL01BANK1234567890"), row(2, "NL02BANK1234567890"));
        var index = new Counterparties(rows);
        context.splitLegacyMappings(index);
        assertThat(context.getAccountMapping())
                .doesNotContainKey("Shop")
                .containsEntry("Unchanged", 2L);
        assertThat(context.hasMissingAccounts()).isTrue();
        context.addMapping(index.taskId(rows.getFirst()), 3L);
        context.splitLegacyMappings(new Counterparties(rows));
        assertThat(context.locateAccount(index.taskId(rows.getFirst()))).isEqualTo(3L);
        assertThat(context.hasMissingAccounts()).isTrue();
    }

    @Test
    void absentIdentifiersShareOneNameTask() {
        var index = new Counterparties(List.of(row(1, null), row(2, " ")));
        assertThat(index.groups()).singleElement().satisfies(group -> {
            assertThat(group.id()).isEqualTo("Shop");
            assertThat(group.ambiguous()).isFalse();
            assertThat(group.maskedIdentifier()).isNull();
            assertThat(group.conflictsWith("NL01BANK1234567890")).isFalse();
        });
    }

    private TransactionDTO row(long number, String iban) {
        return new TransactionDTO(
                null, null, number, null, null, null, null, null, iban, "Shop", null, null,
                List.of(), null);
    }
}
