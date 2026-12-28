package com.decoupledx.teammanagement.matchsides

import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.TeamManagementApplication
import com.decoupledx.teammanagement.testinfra.JwtSupport
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.setup.MockMvcBuilders

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@AutoConfigureMockMvc
class ReferenceProposalIntegrationSpec extends ProposalFixtures {

    @Autowired TransactionRunner tx

    def "test_BV-018_BV-036_creates_draft_from_kickoff_and_resolves_default_without_writing_ratings"() {
        given:
        def ids = players(10)
        position(ids.first(), "ATTACKER", "GK")
        def match = kickoff(ids)
        def extra = player("Not in kickoff")
        jdbc.update("INSERT INTO match_ballots VALUES (?, ?, ?)", match, extra, KICKOFF)

        when:
        def draft = proposed(match)

        then:
        draft.state == "DRAFT"
        draft.generation == 1
        draft.seed ==~ /\d+/
        [draft.sideA.size(), draft.sideB.size(), draft.bench.size()] == [5, 5, 0]
        (draft.sideA + draft.sideB).toSet() == ids*.toString().toSet()
        draft.strengths*.power.unique() == [50]
        draft.strengths.find { it.profileId == ids.first().toString() }.preferredPositions == ["ATTACKER", "GK"]
        draft.strengths.count { it.preferredPositions == [] } == 9
        draft.strengths.every { it.votedAt }
        draft.kickoffAt == KICKOFF.toInstant().toString()
        draft.balanceScore == 15
        draft.penaltyScore == 15
        rows("player_ratings") == 0
        frozen(match, 1).every { it.initial && it.power == 50 && it.rating.mean == 25 && it.rating.variance > 69 }
        generation(match, 1).publication.source.resultRevision == 0
        body(read(match).andExpect(header().string("Cache-Control", "no-store"))) == draft
    }

    def "test_BV-019_tournaments_do_not_create_proposals"() {
        given:
        def match = kickoff(players(2), size)

        expect:
        submit(match).andExpect(status().isConflict()).andExpect(jsonPath('$.title').value("PROPOSAL_UNSUPPORTED_SIZE"))
        rows("assignment_proposals") == 0
        rows("proposal_generations") == 0

        where:
        size << [15, 18]
    }

    def "test_BV-020_rejects_out_of_range_rosters_without_a_draft"() {
        given:
        def match = kickoff(players(count))

        expect:
        submit(match).andExpect(status().isConflict()).andExpect(jsonPath('$.title').value(code))
        rows("assignment_proposals") == 0
        rows("assignment_sides") == 0

        where:
        count | code
        1     | "PROPOSAL_ROSTER_TOO_SMALL"
        17    | "PROPOSAL_ROSTER_TOO_LARGE"
    }

    def "test_BV-021_BV-022_BV-044_seed_replays_oriented_weighted_optimum_with_fractional_power_and_ordered_positions"() {
        given:
        def ids = players(4)
        position(ids[0], "ATTACKER", "GK")
        position(ids[1], "DEFENDER", "GK")
        position(ids[2], "ATTACKER")
        // The equal-power pairing is [0,1] / [2,3], which gives a keeper mismatch of two.
        [30.125d, 25.25d, 29.875d, 25.5d].eachWithIndex { mean, i -> estimate(ids[i], mean) }
        def match = kickoff(ids, 12)

        when:
        def proposal = proposed(match)
        def evidence = generation(match, 1)
        def strengths = frozen(match, 1)
        def replayed = replay(evidence, strengths)

        then:
        strengths.collectEntries { [(it.profileId): it.power] } == [
                (ids[0].toString()): 60.25d, (ids[1].toString()): 50.5d,
                (ids[2].toString()): 59.75d, (ids[3].toString()): 51.0d
        ]
        [proposal.sideA.toSet(), proposal.sideB.toSet()].toSet() ==
                [ids[0..1]*.toString().toSet(), ids[2..3]*.toString().toSet()].toSet()
        evidence.evaluation.score.positionImbalance == 5
        evidence.evaluation.score.powerImbalance == 0d
        evidence.evaluation.score.balanceScore == 25d
        evidence.original == replayed.lineup
        proposal.sideA == replayed.lineup.sideA
        proposal.sideB == replayed.lineup.sideB
        proposal.balanceScore == replayed.score
        evidence.policyVersion == "F-P16-v1"
        Math.abs(evidence.evaluation.forecast.values().sum() - 1d) < 1e-12

        when:
        def next = body(submit(match, "/regenerate").andExpect(status().isOk()))
        def nextEvidence = generation(match, 2)

        then:
        next.seed != proposal.seed
        nextEvidence.original == replay(nextEvidence, frozen(match, 2)).lineup
        next.balanceScore == 25
        generation(match, 1) == evidence
    }

    def "test_BV-023_uses_same_team_pairing_history_and_side_orientation_but_not_foreign_or_bench_history"() {
        given:
        def ids = players(4)
        def cold = proposed(kickoff(ids))
        UUID prior = UUID.randomUUID()
        UUID foreignTeam = team("Foreign history")
        3.times {
            UUID game = UUID.randomUUID()
            history(teamId, game, ids[0], "A")
            history(teamId, game, ids[1], "A")
            history(teamId, game, ids[2], "BENCH")
            history(foreignTeam, game, ids[2], "B")
            history(foreignTeam, game, ids[3], "B")
        }
        history(teamId, prior, ids[2], "B")
        def match = kickoff(ids)

        when:
        def warm = proposed(match)
        def evidence = generation(match, 1)

        then:
        cold.penaltyScore == 0
        [warm.sideA, warm.sideB].every { !it.containsAll(ids[0..1]*.toString()) }
        warm.sideA.contains(ids[2].toString())
        evidence.history.pairs.size() == 1
        evidence.history.pairs.first().together == 3
        evidence.history.rotations.find { it.profileId == ids[2].toString() }.onB == 1
        warm.penaltyScore == 6
        evidence.original == replay(evidence, frozen(match, 1)).lineup
    }

    def "test_BV-024_equal_halves_and_one_rating_independent_seeded_bench_for_odd_rosters"() {
        given:
        def ids = players(n)
        estimate(ids.first(), 38.125d)
        def match = kickoff(ids)

        when:
        def draft = proposed(match)
        def expected = replay(generation(match, 1), frozen(match, 1))

        then:
        [draft.sideA.size(), draft.sideB.size(), draft.bench.size()] == [n.intdiv(2), n.intdiv(2), n % 2]
        (draft.sideA + draft.sideB + draft.bench).toSet() == ids*.toString().toSet()
        draft.bench == expected.lineup.bench

        where:
        n << [2, 3, 11, 16]
    }

    def "test_BV-025_BV-026_BV-027_BV-067_BV-071_swaps_frozen_reseeds_fresh_keeps_generations_and_finalizes_once"() {
        given:
        def ids = players(5)
        position(ids[0], "GK", "MIDFIELDER")
        estimate(ids[0], 26.125d)
        def match = kickoff(ids)
        def draft = proposed(match)
        def original = generation(match, 1)
        def evidence = frozen(match, 1)
        def changed = ids[0]
        position(changed, "DEFENDER", "ATTACKER")
        def earlier = kickoff(ids[0..1])
        mvc.perform(post(url(earlier).replace("/proposal", "/result")).with(JwtSupport.account(CAPTAIN))
                .contentType("application/json").content(json.writeValueAsString(
                        [sideA: [ids[0]], sideB: [ids[1]], scoreA: 10, scoreB: 9])))
                .andExpect(status().isCreated())
        assert awaitReaction(10_000) { rows("event_publication") == 0 }

        when:
        def swap = exchange(match, draft.sideA.first(), draft.sideB.first())
        def swapBench = exchange(match, swap.sideA.first(), swap.bench.first())

        then:
        swap.generation == 1
        swap.adjusted
        swap.adjustedBy == captain.toString()
        swap.sideA.contains(draft.sideB.first())
        swap.sideB.contains(draft.sideA.first())
        swapBench.bench == [swap.sideA.first()]
        swapBench.sideA.contains(swap.bench.first())
        swapBench.strengths == draft.strengths
        swapBench.balanceScore == Math.round(objective(swapBench.sideA, swapBench.sideB, evidence, original.history).doubleValue())
        frozen(match, 1) == evidence
        generation(match, 1) == original
        rows("assignment_history") == 0

        when:
        def next = body(submit(match, "/regenerate").andExpect(status().isOk()))
        def newEvidence = generation(match, 2)
        def frozenNext = frozen(match, 2)
        def finalized = body(submit(match, "/finalize").andExpect(status().isOk()))
        def again = body(submit(match, "/finalize").andExpect(status().isOk()))
        mvc.perform(put(url(earlier).replace("/proposal", "/result")).with(JwtSupport.account(CAPTAIN))
                .contentType("application/json").content('{"scoreA":10,"scoreB":1,"version":0}'))
                .andExpect(status().isOk())
        assert awaitReaction(10_000) { rows("event_publication") == 0 }

        then:
        next.generation == 2
        next.seed != draft.seed
        !next.adjusted
        next.strengths.find { it.profileId == changed.toString() }.preferredPositions == ["DEFENDER", "ATTACKER"]
        newEvidence.publication.source.resultRevision == 1
        frozenNext.find { it.profileId == changed.toString() }.rating.mean !=
                evidence.find { it.profileId == changed.toString() }.rating.mean
        original.original == replay(original, evidence).lineup
        newEvidence.original == replay(newEvidence, frozenNext).lineup
        generation(match, 1) == original
        generation(match, 2) == newEvidence
        frozen(match, 2) == frozenNext
        finalized.state == "FINALIZED"
        again == finalized
        body(read(match)) == finalized
        assigned(match, "A") == finalized.sideA.toSet()
        assigned(match, "B") == finalized.sideB.toSet()
        assigned(match, "BENCH") == finalized.bench.toSet()
        rows("assignment_history") == 5
        submit(match, "/swaps", CAPTAIN, [playerA: finalized.sideA.first(), playerB: finalized.sideB.first()])
                .andExpect(status().isConflict()).andExpect(jsonPath('$.title').value("PROPOSAL_ALREADY_FINALIZED"))
        submit(match, "/regenerate").andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("PROPOSAL_ALREADY_FINALIZED"))
    }

    def "test_BV-028_BV-071_finalize_and_regenerate_contend_one_wins_with_no_partial_history"() {
        given:
        def match = kickoff(players(4))
        proposed(match)
        def pool = Executors.newFixedThreadPool(2)

        when:
        def requests = tx.run({
            jdbc.queryForObject("SELECT id FROM assignment_proposals WHERE match_id = ? FOR UPDATE", UUID, match)
            def pending = ["/finalize", "/regenerate"].collect { action ->
                pool.submit({ submit(match, action).andReturn().response.status } as Callable<Integer>)
            }
            assert awaitReaction(5000) {
                jdbc.execute("SELECT pg_stat_clear_snapshot()")
                jdbc.queryForObject("""
                        SELECT count(*) FROM pg_stat_activity
                        WHERE wait_event_type = 'Lock' AND query LIKE '%UPDATE assignment_proposals%'
                        """, Integer) >= 2
            }
            pending
        } as Supplier)
        def responses = requests.collect { it.get(10, TimeUnit.SECONDS) }
        def proposal = body(read(match))

        then:
        responses.sort(false) == [200, 409]
        if (responses[0] == 200) {
            assert proposal.state == "FINALIZED" && proposal.generation == 1
            assert rows("assignment_history") == 4 && rows("proposal_generations") == 1
        } else {
            assert proposal.state == "DRAFT" && proposal.generation == 2
            assert rows("assignment_history") == 0 && rows("proposal_generations") == 2
        }

        cleanup:
        pool?.shutdownNow()
    }

    def "test_BV-029_only_local_admin_at_kickoff_may_create_for_that_team"() {
        given:
        player("Member", MEMBER)
        def ids = players(2)
        def match = kickoff(ids)
        def future = kickoff([], 10, KICKOFF.plusDays(2))

        expect:
        submit(match, "", MEMBER).andExpect(status().isForbidden()).andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        submit(match, "", FOREIGN).andExpect(status().isForbidden()).andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        submit(future).andExpect(status().isConflict()).andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        submit(UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath('$.title').value("MATCH_NOT_FOUND"))
        rows("assignment_proposals") == 0
    }

    def "test_BV-030_BV-059_flag_on_filters_roster_power_and_never_grants_cross_team_access"() {
        given:
        def member = player("Playing member", MEMBER)
        def platform = player("Platform member", PLATFORM)
        player("Foreign admin", FOREIGN, "ADMIN", team("Other team"))
        position(member, "DEFENDER", "ATTACKER")
        def match = kickoff([captain, member, platform])
        def original = proposed(match)
        position(member, "MIDFIELDER")

        expect:
        original.strengths.every { it.power == 50 }
        body(read(match, PLATFORM, true)) == original
        read(match, FOREIGN).andExpect(status().isForbidden())
        read(match, "platform-outsider", true).andExpect(status().isForbidden())
        def redacted = body(read(match, MEMBER).andExpect(status().isOk()))
        redacted.seed == original.seed
        redacted.generation == 1
        redacted.state == "DRAFT"
        redacted.kickoffAt == original.kickoffAt
        redacted.strengths.find { it.profileId == member.toString() }.preferredPositions == ["DEFENDER", "ATTACKER"]
        redacted.strengths.every { !it.containsKey("power") && !it.containsKey("rating") && !it.containsKey("ratedProfileId") }
        !redacted.containsKey("balanceScore")
        !redacted.containsKey("penaltyScore")
        !original.containsKey("modelVersion")
        !original.containsKey("forecast")
        original.strengths.every { !it.containsKey("rating") && !it.containsKey("initial") }
        submit(match, "/finalize", PLATFORM).andExpect(status().isForbidden())
        rows("assignment_sides") == 3
    }

    def "test_BV-066_delayed_publication_rejects_generation_and_regeneration_without_partial_write"() {
        given:
        def ids = players(4)
        def first = kickoff(ids)
        def second = kickoff(ids)
        def prior = proposed(first)
        def old = generation(first, 1)
        // This is the committed source state before its asynchronous listener has refreshed the publication.
        jdbc.update("UPDATE match_result_rating_revision SET revision = revision + 1")

        when:
        def create = submit(second)
        def regen = submit(first, "/regenerate")

        then:
        create.andExpect(status().isConflict()).andExpect(jsonPath('$.title').value("RATINGS_NOT_CURRENT"))
        regen.andExpect(status().isConflict()).andExpect(jsonPath('$.title').value("RATINGS_NOT_CURRENT"))
        body(read(first)) == prior
        generation(first, 1) == old
        rows("assignment_proposals") == 1
        rows("proposal_generations") == 1
        rows("assignment_sides") == 4
        rows("proposal_strengths") == 4
        rows("assignment_history") == 0

        when:
        ratings.refresh()
        def next = body(submit(first, "/regenerate").andExpect(status().isOk()))
        def fresh = proposed(second)

        then:
        next.generation == 2
        fresh.generation == 1
        generation(first, 2).publication.source.resultRevision == 1
        generation(second, 1).publication.source.resultRevision == 1
    }

    def "test_BV-067_rating_policy_change_preserves_old_forecast_rules_and_only_regeneration_uses_new_publication"() {
        given:
        def ids = players(4)
        def match = kickoff(ids)
        def draft = proposed(match)
        def old = generation(match, 1)
        def strengths = frozen(match, 1)
        def originalMvc = mvc

        when:
        def newContext = new SpringApplicationBuilder(TeamManagementApplication).run(
                "--server.port=0", "--app.security.issuer-uri=",
                "--app.clock.fixed-instant=2026-09-01T10:00:00.123456789Z",
                "--spring.datasource.url=${POSTGRES.jdbcUrl}".toString(),
                "--spring.datasource.username=${POSTGRES.username}".toString(),
                "--spring.datasource.password=${POSTGRES.password}".toString(),
                "--app.uploads.dir=${TEST_UPLOADS_DIR}".toString(),
                "--app.player-power.beta=6.0")
        mvc = MockMvcBuilders.webAppContextSetup(newContext).apply(springSecurity()).build()
        def swapped = exchange(match, draft.sideA.first(), draft.sideB.first())
        def currentEvaluation = parse(jdbc.queryForObject(
                "SELECT evaluation::text FROM assignment_proposals WHERE match_id = ?", String, match))
        def refreshed = body(submit(match, "/regenerate").andExpect(status().isOk()))
        def latest = generation(match, 2)
        def finalized = body(submit(match, "/finalize").andExpect(status().isOk()))

        then:
        swapped.generation == 1
        currentEvaluation.forecast == old.evaluation.forecast
        latest.publication.source.modelVersion != old.publication.source.modelVersion
        latest.evaluation.forecast.draw != old.evaluation.forecast.draw
        latest.policyVersion == old.policyVersion
        refreshed.seed != draft.seed
        replay(latest, frozen(match, 2)).lineup == latest.original
        replay(old, strengths).lineup == old.original
        generation(match, 1) == old
        frozen(match, 1) == strengths
        finalized.finalizedAt == "2026-09-01T10:00:00.123456Z"
        body(submit(match, "/finalize").andExpect(status().isOk())) == finalized

        cleanup:
        mvc = originalMvc
        newContext?.close()
    }

    private Map exchange(UUID match, String left, String right) {
        body(submit(match, "/swaps", CAPTAIN, [playerA: left, playerB: right]).andExpect(status().isOk()))
    }

    private Set<String> assigned(UUID match, String side) {
        jdbc.queryForList("SELECT profile_id::text FROM assignment_history WHERE match_id = ? AND side = ?",
                String, match, side).toSet()
    }

    private void estimate(UUID id, double mean) {
        jdbc.update("""
                INSERT INTO player_ratings
                SELECT ?, 'SERVED', ?, 64.125, 1, ?, revision, 'synthetic', 'test'
                FROM player_rating_publication
                """, id, mean, KICKOFF)
    }

    private void history(UUID team, UUID match, UUID player, String side) {
        jdbc.update("INSERT INTO assignment_history VALUES (?, ?, ?, ?, 'Historic')", team, match, player, side)
    }

    private static Map replay(Map generation, List<Map> strengths) {
        def ids = strengths*.profileId.sort { UUID.fromString(it) }
        def rng = new Random(generation.seed as long)
        def bench = ids.size() % 2 ? [ids[rng.nextInt(ids.size())]] : []
        def playing = ids - bench
        def candidates = (1..<(1 << playing.size())).reverse().findAll { Integer.bitCount(it) == playing.size().intdiv(2) }
        List best = null
        BigDecimal score = null
        int tied = 0
        candidates.each { mask ->
            def a = playing.withIndex().findResults { id, i -> mask & (1 << i) ? id : null }
            BigDecimal value = objective(a, playing - a, strengths, generation.history)
            if (score == null || value < score) {
                best = a
                score = value
                tied = 1
            } else if (value == score && rng.nextInt(++tied) == 0) {
                best = a
            }
        }
        [score: score, lineup: [sideA: best, sideB: playing - best, bench: bench]]
    }

    private static BigDecimal objective(List a, List b, List<Map> strengths, Map history) {
        def power = strengths.collectEntries { [(it.profileId): new BigDecimal(it.power.toString())] }
        def positions = strengths.collectEntries { [(it.profileId): it.preferredPositions] }
        BigDecimal gap = (a.collect { power[it] }.sum() - b.collect { power[it] }.sum()).abs()
        long pairs = (history.pairs.findAll { p -> [a, b].any { it.containsAll([p.first, p.second]) } }*.together.sum(0)) as long
        int position = ["GK", "DEFENDER", "MIDFIELDER", "ATTACKER"].sum { p ->
            Math.abs(a.count { p in positions[it] } - b.count { p in positions[it] }) * (p == "GK" ? 2 : 1)
        } as int
        long rotation = history.rotations.sum(0) { row ->
            row.profileId in a ? Math.abs(row.onA + 1 - row.onB) :
                    row.profileId in b ? Math.abs(row.onA - row.onB - 1) : 0
        } as long
        100 * gap + 10 * pairs + 5 * position + rotation
    }
}
