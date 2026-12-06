package com.jongsoft.finance.health.domain.model;

import com.jongsoft.finance.health.domain.commands.HealthComponentComputed.ComponentType;
import com.jongsoft.finance.health.types.HealthRating;

public final class HealthScoringModelV1 {
    public static final int ALGORITHM_VERSION = 1;
    public static final int MAX_SCORE = 100;

    private HealthScoringModelV1() {}

    public static int weight(ComponentType type) {
        return switch (type) {
            case SAVINGS, DEBT -> 35;
            case BUDGET -> 30;
        };
    }

    public static double savingsScore(double rate) {
        return interpolate(rate, 0, 0.20);
    }

    public static double debtScore(double ratio) {
        return interpolate(ratio, 0.50, 0.15);
    }

    public static double budgetScore(double usage) {
        return interpolate(usage, 1.50, 1);
    }

    private static double interpolate(double value, double worst, double best) {
        return MAX_SCORE * Math.clamp((value - worst) / (best - worst), 0, 1);
    }

    public static HealthRating rating(int score) {
        if (score >= 80) {
            return HealthRating.EXCELLENT;
        }
        if (score >= 60) {
            return HealthRating.GOOD;
        }
        if (score >= 40) {
            return HealthRating.FAIR;
        }
        return HealthRating.AT_RISK;
    }
}
