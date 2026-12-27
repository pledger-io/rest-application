package com.jongsoft.finance.exporter.domain.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/// A view over unresolved mappings. Each job retains its own tasks and lifecycle.
public record AccountReview(List<Decision> decisions, Integer affectedTransactions) {

    public record Reference(String jobSlug, String taskId) {}

    public record Decision(String name, List<Reference> tasks, UserTask.Review review) {}

    /// Use the full normalized identifier for grouping. Masked suffixes can collide.
    private record Identity(String name, String iban, Reference restrictedTo) {}

    public record PendingTask(
            Reference reference,
            String name,
            String iban,
            boolean shareable,
            UserTask.Review review) {
        private Identity identity() {
            return new Identity(name, iban, shareable ? null : reference);
        }

        public UserTask asUserTask() {
            return new UserTask(
                    reference.taskId(), "account-mapping", new AccountMapping(name, null), review);
        }
    }

    public static AccountReview combine(List<PendingTask> tasks) {
        var groups = tasks.stream()
                .collect(Collectors.groupingBy(
                        PendingTask::identity, LinkedHashMap::new, Collectors.toList()));

        List<Decision> decisions = new ArrayList<>();
        int total = 0;
        for (var group : groups.values()) {
            var first = group.getFirst();
            int affected = group.stream()
                    .map(PendingTask::review)
                    .map(UserTask.Review::affectedTransactions)
                    .filter(Objects::nonNull)
                    .reduce(0, Integer::sum);
            List<UserTask.Example> examples = group.stream()
                    .filter(task -> !task.review().examples().isEmpty())
                    .flatMap(task -> task.review().examples().stream())
                    .limit(UserTask.Review.EXAMPLE_LIMIT)
                    .toList();

            decisions.add(new Decision(
                    first.name(),
                    group.stream().map(PendingTask::reference).toList(),
                    new UserTask.Review(first.review().maskedIdentifier(), affected, examples)));

            total += affected;
        }
        return new AccountReview(List.copyOf(decisions), total);
    }
}
