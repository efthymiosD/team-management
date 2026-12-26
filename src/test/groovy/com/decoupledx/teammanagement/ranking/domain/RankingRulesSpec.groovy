package com.decoupledx.teammanagement.ranking.domain

import spock.lang.Specification

/**
 * The ranking math, framework-free: outcome points 3/1/0, the comparator
 * (points DESC → rounded win-rate permille DESC → registration order ASC),
 * the half-up permille rounding and the career-based tier boundaries.
 */
class RankingRulesSpec extends Specification {

    def "the outcome derives from the two scores"() {
        expect:
        RankingRules.outcomeOf(scoreA, scoreB) == outcome
        where:
        scoreA | scoreB || outcome
        3      | 1      || 'A'
        1      | 3      || 'B'
        2      | 2      || 'D'
        0      | 0      || 'D'
        10     | 9      || 'A'
    }

    def "win rate rounds half-up to permille"() {
        expect:
        RankingRules.roundedWinRatePermille(wins, games) == permille
        where:
        wins | games || permille
        0    | 0     || 0
        2    | 3     || 667
        2    | 6     || 333
        1333 | 2000  || 667
        1332 | 2000  || 666
        1    | 2000  || 1
        1    | 1     || 1000
        1_500_000 | 3_000_000 || 500
    }

    def "the tier mapping applies to career points and is null for zero career games"() {
        expect:
        RankingRules.tierFor(points, games) == tier
        where:
        points | games || tier
        0      | 0     || null
        40     | 0     || null
        0      | 1     || "BRONZE"
        9      | 9     || "BRONZE"
        10     | 10    || "SILVER"
        19     | 19    || "SILVER"
        20     | 20    || "GOLD"
        29     | 29    || "GOLD"
        30     | 30    || "PLATINUM"
        39     | 39    || "PLATINUM"
        40     | 40    || "LEGEND"
        100    | 100   || "LEGEND"
    }

    def "a player with games but zero points is BRONZE"() {
        expect:
        RankingRules.tierFor(0, 3) == "BRONZE"
    }

    def "the comparator: points DESC, then rounded permille DESC, then registration order ASC"() {
        expect:
        RankingRules.compareSeasonRows(pointsA, permilleA, orderA, pointsB, permilleB,
                orderB) == sign
        where:
        pointsA | permilleA | orderA | pointsB | permilleB | orderB || sign
        10      | 500       | 1      | 7       | 900       | 2      || -1
        7       | 667       | 1      | 7       | 666       | 2      || -1
        7       | 500       | 2      | 7       | 500       | 1      || 1
        7       | 500       | 1      | 7       | 500       | 1      || 0
        7       | 500       | 2_147_483_648L | 7 | 500       | 1      || 1
    }

    def "the workbook tie-break: equal points AND equal win rate rank by roster order"() {
        expect: "Player A (order 18) ranks above Player B (order 19)"
        def standings = [
                new Standing("Player B", 7, 333, 19),
                new Standing("Player A", 7, 333, 18)]
        def ordered = standings.toSorted(RankingRules.seasonStandingOrder())
        ordered[0].name == "Player A"
        ordered[1].name == "Player B"
    }

    def "the season comparator orders the full row set per the rules"() {
        given:
        def rows = [
                new Standing("Player E", 7, 334, 5),
                new Standing("Player D", 9, 100, 4),
                new Standing("Player C", 7, 666, 3),
                new Standing("Player B", 7, 667, 2),
                new Standing("Player A", 7, 667, 1)]
        when:
        def ordered = rows.toSorted(RankingRules.seasonStandingOrder())
        then:
        ordered*.name == ["Player D", "Player A", "Player B", "Player C", "Player E"]
    }
}

class Standing implements SeasonStanding {

    final String name
    final int points
    final int roundedWinRatePermille
    final long registrationOrder

    Standing(String name, int points, int roundedWinRatePermille, int registrationOrder) {
        this.name = name
        this.points = points
        this.roundedWinRatePermille = roundedWinRatePermille
        this.registrationOrder = registrationOrder
    }

    @Override
    int points() {
        points
    }

    @Override
    int roundedWinRatePermille() {
        roundedWinRatePermille
    }

    @Override
    long registrationOrder() {
        registrationOrder
    }
}
