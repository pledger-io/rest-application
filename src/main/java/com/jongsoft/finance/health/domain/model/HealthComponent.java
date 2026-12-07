package com.jongsoft.finance.health.domain.model;

import com.jongsoft.finance.health.types.UnavailableReason;

import java.util.Map;

public record HealthComponent(
        boolean available,
        UnavailableReason unavailableReason,
        double value,
        int score,
        double weight,
        Map<String, Double> details) {

    public static HealthComponent notComputed() {
        return new HealthComponent(false, null, 0D, 0, 0D, Map.of());
    }

    public static HealthComponent available(
            double value, double score, Map<String, Double> details) {
        return new HealthComponent(true, null, value, (int) Math.round(score), 0, details);
    }

    public static HealthComponent unavailable(UnavailableReason reason) {
        return new HealthComponent(false, reason, 0, 0, 0, Map.of());
    }
}
