package com.jongsoft.finance.exporter.domain.service.transaction;

import com.jongsoft.finance.banking.domain.model.AccountSynonym;
import com.jongsoft.finance.exporter.domain.service.TransactionDTO;

import java.util.*;

/** Derive stable task ids from the immutable snapshot without exposing IBANs in ids. */
final class Counterparties {
    private record Identity(String name, String iban) {
        static Identity of(TransactionDTO row) {
            return new Identity(row.opposingName(), normalize(row.opposingIBAN()));
        }
    }

    record Group(
            String id, String name, String iban, boolean ambiguous, List<TransactionDTO> rows) {
        Optional<String> accountType() {
            if (ambiguous || name == null || name.isBlank() || rows.isEmpty()) {
                return Optional.empty();
            }
            var direction = rows.getFirst().type();
            for (var row : rows) {
                if (row.type() != direction
                        || row.amount() == null
                        || row.amount().signum() == 0
                        || (!iban.isEmpty() && iban.equals(normalize(row.accountIBAN())))) {
                    return Optional.empty();
                }
            }
            // The importer normalizes deposits to DEBIT and payments to CREDIT.
            return switch (direction) {
                case DEBIT -> Optional.of("debtor");
                case CREDIT -> Optional.of("creditor");
                case null, default -> Optional.empty();
            };
        }

        boolean matches(AccountSynonym synonym) {
            return !ambiguous
                    && !conflictsWith(synonym.sourceIban())
                    && !conflictsWith(synonym.account().getIban());
        }

        boolean conflictsWith(String candidate) {
            String saved = normalize(candidate);
            return !iban.isEmpty() && !saved.isEmpty() && !iban.equals(saved);
        }

        String maskedIdentifier() {
            if (iban.isEmpty()) return null;
            return iban.length() <= 6
                    ? "••••"
                    : iban.substring(0, 2) + "••••" + iban.substring(iban.length() - 4);
        }
    }

    private final Map<Identity, Group> groups = new LinkedHashMap<>();

    Counterparties(List<TransactionDTO> rows) {
        var identifiers = new HashMap<String, Set<String>>();
        for (var row : rows) {
            var identity = Identity.of(row);
            identifiers.computeIfAbsent(identity.name(), _ -> new HashSet<>()).add(identity.iban());
        }
        int nextId = 0;
        for (var row : rows) {
            var identity = Identity.of(row);
            var group = groups.get(identity);
            if (group == null) {
                String id = identity.name();
                boolean ambiguous = identifiers.get(id).size() > 1;
                if (ambiguous) {
                    do {
                        id = "mapping-" + ++nextId;
                    } while (identifiers.containsKey(id));
                }
                group = new Group(
                        id, identity.name(), identity.iban(), ambiguous, new ArrayList<>());
                groups.put(identity, group);
            }
            group.rows().add(row);
        }
    }

    Group group(String id) {
        return groups.values().stream()
                .filter(group -> group.id().equals(id))
                .findFirst()
                .orElse(null);
    }

    Collection<Group> groups() {
        return groups.values();
    }

    String taskId(TransactionDTO row) {
        return groups.get(Identity.of(row)).id();
    }

    private static String normalize(String iban) {
        return iban == null ? "" : iban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }
}
