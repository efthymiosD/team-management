package com.decoupledx.teammanagement.matchsides.domain

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalPairDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRotationDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingForecastInfo
import spock.lang.Specification

import java.time.Instant
import java.util.function.BiFunction

import static com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition.*

class CandidateBalancerSpec extends Specification {

    def "unrounded decimal balance bands are inclusive under either orientation"() {
        expect:
        def direct = new RatingForecastInfo(win, 0.1d, loss)
        def reversed = new RatingForecastInfo(loss, 0.1d, win)
        direct.symmetricGap() == gap
        reversed.symmetricGap() == gap
        RatingForecastInfo.balanceBand(direct.symmetricGap()) == band
        RatingForecastInfo.balanceBand(reversed.symmetricGap()) == band

        where:
        win                 | loss                 | gap                  | band
        0.47d               | 0.43d                | 0.02                  | 1
        0.50d               | 0.40d                | 0.05                  | 2
        0.55d               | 0.35d                | 0.10                  | 3
        0.5501d             | 0.3499d              | 0.1001                | 4
        0.4700000000000001d | 0.43d                | 0.02000000000000005   | 2
    }

    def "seeded bench and both orientations match an independent exhaustive objective on eleven players"() {
        given:
        def positions = [[GK, DEFENDER], [GK], [ATTACKER, MIDFIELDER], [], [DEFENDER],
                         [MIDFIELDER], [], [ATTACKER], [DEFENDER, MIDFIELDER], [ATTACKER], []]
        def players = positions.withIndex().collect { position, i ->
            def id = new UUID(0, i + 1)
            new ProposalStrengthDataValue(id, id, "Synthetic", Instant.EPOCH, 50 + i,
                    new RatingEstimateInfo(21 + i, 9 + (i * i % 23)), false, position)
        }
        def ids = players*.profileId()
        def pairs = (0..<10).collect { i -> new ProposalPairDataValue(ids[i], ids[i + 1], i + 1) }
        def rotations = (0..<11).collect { i -> new ProposalRotationDataValue(ids[i], i + 1, i % 3) }
        def history = new ProposalHistoryDataValue(pairs, rotations)
        long seed = 937L
        def bench = players[new Random(seed).nextInt(players.size())]
        def playing = players - bench
        def work = [*playing].sort { it.profileId() }
        def all = (0..<(1 << work.size())).findAll { Integer.bitCount(it) == 5 }.collect { mask ->
            def a = work.findAll { (mask & (1 << work.indexOf(it))) != 0 }
            def b = work - a
            [a*.profileId(), b*.profileId(), key(a, b, pairs, rotations)]
        }
        def best = all.collect { it[2] }.min { x, y -> order(x, y) }

        when:
        def ref = new ReferenceBalancer().choose(players, history, seed)
        def chosen = CandidateBalancer.choose(players.reverse(), history, seed, model())

        then:
        ref.lineup().bench() == [bench.profileId()]
        chosen.lineup().bench() == ref.lineup().bench()
        chosen.lineup().sideA().size() == 5 && chosen.lineup().sideB().size() == 5
        all.find { it[0] == chosen.lineup().sideA() && it[1] == chosen.lineup().sideB() }[2] == best
        def s = chosen.score()
        [s.band(), s.band() == 4 ? s.gap() : 0, s.keepers(), s.otherPositions(), s.variance(),
         s.pairing(), s.rotation(), s.gap()] == best
        chosen == CandidateBalancer.choose(players, history, seed, model())
    }

    def "outside all balance bands a smaller gap wins despite worse keeper balance"() {
        given:
        def players = [0, 1, 3, 10].withIndex().collect { delta, i ->
            def id = new UUID(0, i + 1)
            new ProposalStrengthDataValue(id, id, "Synthetic", Instant.EPOCH, 50,
                    new RatingEstimateInfo(25 + delta, 10), false, i in [0, 3] ? [GK] : [])
        }
        BiFunction forecast = { a, b ->
            double gap = Math.abs(a.sum { it.mean() } - b.sum { it.mean() }) / 40d
            new RatingForecastInfo(0.45d + gap, 0.1d, 0.45d - gap)
        }

        when:
        def selected = CandidateBalancer.choose(players, new ProposalHistoryDataValue([], []), 11L, forecast)

        then:
        selected.score().band() == 4
        Math.abs(selected.score().gap().doubleValue() - 0.15d) < 1e-12d
        selected.score().keepers() == 2
    }

    def "wholly tied splits use the reference seed and tie selection"() {
        given:
        def players = (1..11).collect { i ->
            def id = new UUID(0, i)
            new ProposalStrengthDataValue(id, id, "Synthetic", Instant.EPOCH, 50,
                    new RatingEstimateInfo(25d, 10d), false, [])
        }
        def history = new ProposalHistoryDataValue([], [])

        expect:
        (1L..8L).collect { seed ->
            def candidate = CandidateBalancer.choose(players.reverse(), history, seed, model()).lineup()
            assert candidate == new ReferenceBalancer().choose(players, history, seed).lineup()
            candidate
        }.toSet().size() > 1
    }

    private static BiFunction model() {
        { a, b ->
            BigDecimal delta = (a.sum { it.mean() } - b.sum { it.mean() }) * 0.004
            new RatingForecastInfo((0.45 + delta).doubleValue(), 0.1d, (0.45 - delta).doubleValue())
        } as BiFunction
    }

    private static List key(List a, List b, List pairs, List rotations) {
        def forecast = model().apply(a*.rating(), b*.rating())
        BigDecimal gap = (new BigDecimal(Double.toString(forecast.aWins())) -
                new BigDecimal(Double.toString(forecast.bWins()))).abs() / 2
        int band = gap <= 0.02 ? 1 : gap <= 0.05 ? 2 : gap <= 0.10 ? 3 : 4
        def positions = PreferredPosition.values().collectEntries { position ->
            [(position): Math.abs(a.count { position in it.preferredPositions() } -
                    b.count { position in it.preferredPositions() })]
        }
        def variance = Math.abs(a.sum { it.rating().variance() } - b.sum { it.rating().variance() })
        def aIds = a*.profileId()
        def bIds = b*.profileId()
        def pairing = pairs.sum { pair ->
            (aIds.containsAll([pair.first(), pair.second()]) || bIds.containsAll([pair.first(), pair.second()])) ?
                    pair.together() : 0
        }
        def rotation = rotations.sum { row ->
            int addition = row.profileId() in aIds ? 1 : row.profileId() in bIds ? -1 : 0
            addition == 0 ? 0 : Math.abs(row.onA() - row.onB() + addition)
        }
        [band, band == 4 ? gap : 0, positions[GK], positions.findAll { p, _ -> p != GK }.values().sum(),
         variance, pairing, rotation, gap]
    }

    private static int order(List a, List b) {
        (0..<a.size()).collect { a[it] <=> b[it] }.find { it != 0 } ?: 0
    }
}
