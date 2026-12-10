package com.das.assessment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

public final class Scoring {
    private Scoring() {}

    public enum Grade {
        S("1.0"), A("0.8"), B("0.6"), C("0.4"), D("0.2"), NOT_DONE("0.0");
        private final BigDecimal rate;
        Grade(String rate) { this.rate = new BigDecimal(rate); }

        public BigDecimal points(int maximum) {
            if (maximum <= 0) throw new IllegalArgumentException("配点が範囲外です。");
            return rate.multiply(BigDecimal.valueOf(maximum));
        }
    }

    public record Summary(BigDecimal total, int maximum, BigDecimal average, String rank) {}

    public static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static BigDecimal roleAverage(List<BigDecimal> values) {
        if (!List.of(1,2,5).contains(values.size()) || values.stream().anyMatch(v -> !inRange(v, 40))) {
            throw new IllegalArgumentException("役職点または担当役職数が範囲外です。");
        }
        return sum(values).divide(BigDecimal.valueOf(values.size()));
    }

    public static Summary summarize(List<BigDecimal> individualTotals) {
        if (individualTotals.isEmpty() || individualTotals.stream().anyMatch(v -> !inRange(v, 100))) {
            throw new IllegalArgumentException("総合点が範囲外か、未入力です。");
        }
        int count = individualTotals.size();
        BigDecimal total = sum(individualTotals);
        return new Summary(total, 100 * count, total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP),
            rank(total, count));
    }

    public static String rank(BigDecimal total, int divisor) {
        for (int threshold : new int[]{90,80,70,60}) {
            if (total.compareTo(BigDecimal.valueOf((long) threshold * divisor)) >= 0) {
                return switch (threshold) {
                    case 90 -> "S";
                    case 80 -> "A";
                    case 70 -> "B";
                    default -> "C";
                };
            }
        }
        return "D";
    }

    private static boolean inRange(BigDecimal value, int max) {
        return value.signum() >= 0 && value.compareTo(BigDecimal.valueOf(max)) <= 0;
    }
}
