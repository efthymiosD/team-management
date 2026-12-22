package com.decoupledx.teammanagement.competition.domain;

import java.util.Comparator;

/**
 * The ranking rules: outcome points 3/1/0, the comparator (points DESC →
 * rounded win-rate permille DESC → registration order ASC), and the
 * CAREER-based tiers. Win rate excludes draws from the numerator but
 * includes them in the denominator; the permille rounding is half-up (Excel
 * ROUND semantics). Tier is null for zero games — the null rule applies to
 * the career counter.
 */
public final class RankingRules {

    public static final int WIN_POINTS = 3;
    public static final int DRAW_POINTS = 1;
    public static final int LOSS_POINTS = 0;

    private RankingRules() {
    }

    /** A: scoreA > scoreB · B: scoreB > scoreA · D: tie. */
    public static char outcomeOf(int scoreA, int scoreB) {
        if (scoreA > scoreB) {
            return 'A';
        }
        if (scoreB > scoreA) {
            return 'B';
        }
        return 'D';
    }

    /** Half-up rounding of wins/games to permille — the comparator's sort key. */
    public static int roundedWinRatePermille(int wins, int games) {
        if (games == 0) {
            return 0;
        }
        return Math.floorDiv(2 * wins * 1000 + games, 2 * games);
    }

    /**
     * The CAREER tier from career points — null for zero career games (even
     * with zero points). Mapping: BRONZE 0–9 / SILVER 10–19 / GOLD 20–29 /
     * PLATINUM 30–39 / LEGEND 40+.
     */
    public static String tierFor(int points, int games) {
        if (games == 0) {
            return null;
        }
        if (points < 10) {
            return "BRONZE";
        }
        if (points < 20) {
            return "SILVER";
        }
        if (points < 30) {
            return "GOLD";
        }
        if (points < 40) {
            return "PLATINUM";
        }
        return "LEGEND";
    }

    /**
     * The comparator: points DESC, rounded win-rate permille DESC,
     * registration order ASC (earlier registered ranks higher).
     */
    public static int compareSeasonRows(int pointsA, int permilleA, int orderA,
            int pointsB, int permilleB, int orderB) {
        if (pointsA != pointsB) {
            return pointsA > pointsB ? -1 : 1;
        }
        if (permilleA != permilleB) {
            return permilleA > permilleB ? -1 : 1;
        }
        return Integer.compare(orderA, orderB);
    }

    /** The full season-row comparator (same keys as {@link #compareSeasonRows}). */
    public static Comparator<SeasonStanding> seasonStandingOrder() {
        return Comparator.comparingInt(SeasonStanding::points).reversed()
                .thenComparing(Comparator.comparingInt(SeasonStanding::roundedWinRatePermille)
                        .reversed())
                .thenComparingInt(SeasonStanding::registrationOrder);
    }
}
