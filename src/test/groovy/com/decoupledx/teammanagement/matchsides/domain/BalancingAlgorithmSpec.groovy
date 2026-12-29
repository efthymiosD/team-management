package com.decoupledx.teammanagement.matchsides.domain

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalPairDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRotationDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo
import spock.lang.Specification

import java.time.Instant

import static com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition.ATTACKER
import static com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition.DEFENDER
import static com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition.GK

class BalancingAlgorithmSpec extends Specification {

    private static final ProposalHistoryDataValue COLD = new ProposalHistoryDataValue([], [])

    private final ReferenceBalancer balancer = new ReferenceBalancer()

    def "canonical seed is reproducible varies ties and does not use power for bench"() {
        given:
        def roster = (1..5).collect { player(it, 50) }

        when:
        def first = balancer.choose(roster, COLD, seed)
        def reversed = balancer.choose(roster.reverse(), COLD, seed)
        def different = balancer.choose(roster, COLD, seed + 100_000)
        def withRatings = balancer.choose((1..5).collect { player(it, it * 5) }, COLD, seed)

        then:
        first == reversed
        first.score().balanceScore() == 0
        different.score().balanceScore() == 0
        first.lineup().bench() == withRatings.lineup().bench()
        def options = (seed..seed + 15).collect { balancer.choose(roster, COLD, it).lineup() }.toSet()
        options.size() > 1

        where:
        seed << [5L, 19L, 23456L]
    }

    def "exact reference terms ignore bench and unset positions and score both orientations"() {
        given:
        def (a, b, c, d, bench) = [player(1, 50.125d, [GK, ATTACKER]), player(2, 50d),
                                 player(3, 50d, [ATTACKER]), player(4, 50d), player(5, 95d, [GK])]
        def history = new ProposalHistoryDataValue(
                [new ProposalPairDataValue(a.profileId(), b.profileId(), 1),
                 new ProposalPairDataValue(a.profileId(), bench.profileId(), 100)],
                [new ProposalRotationDataValue(a.profileId(), 5, 1),
                 new ProposalRotationDataValue(bench.profileId(), 100, 0)])
        def left = new ProposalLineupDataValue([a, b]*.profileId(), [c, d]*.profileId(), [bench.profileId()])
        def right = new ProposalLineupDataValue(left.sideB(), left.sideA(), left.bench())
        def roster = [a, b, c, d, bench]

        when:
        def scored = balancer.score(roster, history, left)
        def reversed = balancer.score(roster, history, right)

        then:
        scored.powerImbalance() == 0.125G
        scored.pairingPenalty() == 1
        scored.positionImbalance() == 2
        scored.sideRotation() == 5
        scored.balanceScore() == 37.5G
        reversed.sideRotation() == 3
        reversed.balanceScore() == 35.5G
    }

    def "seeded choice finds the weighted optimum across every oriented split"() {
        given:
        def roster = [player(1, 60.25d, [ATTACKER, GK]), player(2, 50.5d, [DEFENDER, GK]),
                      player(3, 59.75d, [ATTACKER]), player(4, 51d)]
        def objective = { List a, List b ->
            def powerGap = (a.sum { it.power() } - b.sum { it.power() }).abs()
            def positions = [GK, DEFENDER, ATTACKER].sum { role ->
                (a.count { role in it.preferredPositions() } - b.count { role in it.preferredPositions() }).abs()
                        * (role == GK ? 2 : 1)
            }
            100 * powerGap + 5 * positions
        }
        def scores = (0..3).collectMany { i ->
            ((i + 1)..<4).collect { j -> objective([roster[i], roster[j]], roster - [roster[i], roster[j]]) }
        }

        when:
        def selected = balancer.choose(roster, COLD, 12345L)

        then:
        selected.score().balanceScore() == scores.min()
        selected.score().balanceScore() == 25G
        [selected.lineup().sideA().toSet(), selected.lineup().sideB().toSet()].toSet() ==
                [roster[0..1]*.profileId().toSet(), roster[2..3]*.profileId().toSet()].toSet()
    }

    private static ProposalStrengthDataValue player(int id, double power, List positions = []) {
        UUID profile = new UUID(0, id)
        new ProposalStrengthDataValue(profile, profile, "Player ${id}".toString(), Instant.EPOCH, power,
                new RatingEstimateInfo(25d, 70d), false, positions)
    }
}
