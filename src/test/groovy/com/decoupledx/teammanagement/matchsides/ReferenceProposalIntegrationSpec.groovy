package com.decoupledx.teammanagement.matchsides

import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed
import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowComparisonService
import org.springframework.beans.factory.annotation.Autowired

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

class ReferenceProposalIntegrationSpec extends ProposalFixtures {

    @Autowired MatchBallotCloseJobs closeJobs
    @Autowired TransactionRunner tx
    @Autowired ShadowComparisonService shadow

    def "the close-time event creates exactly one automatic draft; the same close redelivered is a no-op"() {
        given: "ten voters — a SOFT_LOCKED ballot closing at FREEZE"
        def squad = squadOf(10)
        UUID match = confirmed(squad.keySet())
        def draft = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def inputs = capture(match)
        def evidence = asAccount(CAPTAIN) { shadowEvidence(match) }
        def pool = Executors.newFixedThreadPool(2)

        when: "the SAME close (same closedAt) is redelivered"
        (1..2).collect { pool.submit({ redeliver(match) } as Runnable) }.each { it.get(10, TimeUnit.SECONDS) }

        then: "the draft, its inputs and the first shadow evidence are untouched"
        draft.state() == "DRAFT"
        draft.proposedBy() == null
        [draft.sideA().size(), draft.sideB().size(), draft.bench().size()] == [5, 5, 0]
        (draft.sideA() + draft.sideB() + draft.bench()).toSet() == squad.values().toSet()
        draft.strengths()*.power().unique() == [50]
        and: "the admin view carries the side totals, the strip and the capture instant (FEAT-004)"
        draft.totalPowerA() == 5 * 50
        draft.totalPowerB() == 5 * 50
        draft.totalPowerBench() == null
        draft.balanceScore() == 0 && draft.penaltyScore() == 0
        draft.powerImbalance() == 0.0 && draft.pairingPenalty() == 0L
        draft.positionImbalance() == 0 && draft.sideRotation() == 0L
        Math.abs((draft.aWins() + draft.draw() + draft.bWins()) - 1.0d) < 1.0E-9
        draft.generatedAt() == FREEZE.toInstant()
        capture(match) == inputs
        inputs.origin == "AUTOMATIC"
        inputs.cutoffAt == FREEZE.toInstant().toString()
        inputs.capturedAt == FREEZE.toInstant().toString()
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == draft
        evidence.status() == "CAPTURED"
        shadowEvidence(match) == evidence
        historyCount() == 0

        cleanup:
        pool?.shutdownNow()
    }

    def "a rolled-back close publishes nothing and the retry succeeds"() {
        given:
        UUID match = schedule(squadOf(10).keySet())
        clock.at(FREEZE)

        when:
        tx.run({
            closeJobs.runDue()
            throw new IllegalStateException("rollback test")
        } as Runnable)

        then:
        thrown(IllegalStateException)
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_INPUTS_UNAVAILABLE"

        when:
        closeJobs.runDue()

        then:
        asAccount(CAPTAIN) { proposals.proposal(teamId, match).revision() } == 0
    }

    def "an OPEN ballot closes without confirmation: no proposal, manual recovery unavailable"() {
        given: "three voters — no preset met"
        def squad = squadOf(3)
        UUID match = schedule(squad.keySet())
        clock.at(FREEZE)
        closeAtFreeze()

        expect: "the ballot closed and the match stays DRAFT"
        asAccount(CAPTAIN) { matches.detail(teamId, match).status() } == "DRAFT"
        asAccount(CAPTAIN) { matches.detail(teamId, match).ballotState() } == "CLOSED"
        and: "no proposal and no manual recovery without a confirmed size"
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_INPUTS_UNAVAILABLE"
        asAccount(CAPTAIN) { shadowEvidence(match).status() } == "MISSING"
    }

    def "proposal authorization holds: admin-only, unknown match, never a cancelled match"() {
        given:
        def squad = squadOf(10)
        UUID match = confirmed(squad.keySet())
        def voter = squad.keySet().first()
        clock.at(FREEZE.minusDays(1))
        def unconfirmed = schedule(squadOf(3).keySet())

        expect:
        asAccount(voter) { rejected { proposals.propose(teamId, match) } } == "NOT_TEAM_ADMIN"
        asAccount(FOREIGN) { rejected { proposals.proposal(teamId, match) } } == "NOT_TEAM_MEMBER"
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, UUID.randomUUID()) } } == "PROPOSAL_NOT_FOUND"

        when: "a match is cancelled before its ballot ever closed"
        asAccount(CAPTAIN) { matches.cancel(teamId, unconfirmed) }

        then: "no proposal is created for a CANCELLED match"
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, unconfirmed) } } == "PROPOSAL_WINDOW_CLOSED"
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, unconfirmed) } } == "PROPOSAL_NOT_FOUND"
    }

    def "a fill-in confirmation republishes the close and generates the proposal from the fill-in roster"() {
        given: "three voters whose ballot closed unfilled"
        def squad = squadOf(3)
        UUID match = schedule(squad.keySet())
        clock.at(FREEZE)
        closeAtFreeze()
        def fillers = (1..7).collect { join("filler-fixin-" + it) }

        when: "the fill-in confirms AFTER the close time — a NEW closedAt replaces the record"
        clock.at(FREEZE.plusMinutes(2))
        asAccount(CAPTAIN) {
            matches.confirm(teamId, match, fillers, 0)
        }

        then: "confirmed MANUAL with the proposal generated from the fill-in roster"
        asAccount(CAPTAIN) { matches.detail(teamId, match).status() } == "CONFIRMED"
        asAccount(CAPTAIN) { matches.detail(teamId, match).confirmedSize() } == 10
        def proposal = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        proposal.proposedBy() == null
        [proposal.sideA().size(), proposal.sideB().size(), proposal.bench().size()] == [5, 5, 0]
        (proposal.sideA() + proposal.sideB() + proposal.bench()).toSet() ==
                (squad.values() + fillers).toSet()
        and: "the proposal is the fill-in close's capture (cutoff/captured at the confirm instant)"
        capture(match).cutoffAt == "2026-09-01T10:02:00Z"
        capture(match).capturedAt == "2026-09-01T10:02:00Z"
        and: "the republished close produced its own qualifying shadow evidence"
        asAccount(CAPTAIN) { shadowEvidence(match).status() } == "CAPTURED"

        when: "the FIRST close event is redelivered (a stale closedAt — never reprocessed)"
        redeliver(match)
        and: "the fill-in close is redelivered (the SAME close — a no-op)"
        tx.run({
            events.publish(new MatchBallotClosed(teamId, match,
                    FREEZE.plusMinutes(2).toInstant()))
        } as Runnable)

        then: "the proposal and its capture are untouched"
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == proposal
        capture(match).cutoffAt == "2026-09-01T10:02:00Z"
    }

    def "a fill-in confirmed match with a skipped automatic capture still plays and reports from its captured roster"() {
        given: "three voters whose ballot closed unfilled and the close event paused mid-flight"
        def squad = squadOf(3)
        UUID match = schedule(squad.keySet())
        clock.at(FREEZE)
        closeAtFreeze()
        delivery.paused = true

        when: "the fill-in confirms to the preset while the republished event is never delivered"
        def fillers = (1..7).collect { join("filler-skip-" + it) }
        clock.at(FREEZE.plusMinutes(2))
        asAccount(CAPTAIN) {
            matches.confirm(teamId, match, fillers, 0)
        }

        then: "confirmed MANUAL, the close captured — and NO proposal (the capture was skipped)"
        asAccount(CAPTAIN) { matches.detail(teamId, match).status() } == "CONFIRMED"
        asAccount(CAPTAIN) { matches.detail(teamId, match).confirmedSize() } == 10
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"

        when: "the confirmed roster is the reporting fallback"
        clock.at(UPCOMING.plusHours(2))
        def ids = (squad.values() + fillers).toList()
        def saved = asAccount(CAPTAIN) {
            matches.recordResult(teamId, match, 3, 2, ids.take(5), ids.drop(5))
        }

        then:
        saved.sideA()*.profileId().toSet() == ids.take(5).toSet()
        saved.sideB()*.profileId().toSet() == ids.drop(5).toSet()
        and: "delivering the skipped close later admits NO retroactive proposal"
        delivery.resume()
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
    }

    def "a committed result closes proposal writes; edit or deletion never reopens them"() {
        given:
        def squad = squadOf(10)
        UUID match = confirmed(squad.keySet())
        def first = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        clock.at(UPCOMING.plusHours(2))
        def ids = squad.values().toList()

        when:
        asAccount(CAPTAIN) {
            tx.run({
                matches.recordResult(teamId, match, 5, 2, first.sideB(), first.sideA())
                throw new IllegalStateException("rollback test")
            } as Runnable)
        }

        then:
        thrown(IllegalStateException)
        asAccount(CAPTAIN) { rejected { matches.result(teamId, match) } } == "RESULT_NOT_FOUND"

        when:
        def next = asAccount(CAPTAIN) { proposals.regenerate(teamId, match, first.revision()) }
        def result = asAccount(CAPTAIN) { matches.recordResult(teamId, match, 5, 2, next.sideB(), next.sideA()) }
        asAccount(CAPTAIN) {
            matches.editResult(teamId, match, 6, 2, result.version())
            matches.deleteResult(teamId, match)
        }
        redeliver(match)

        then:
        result.scoreA() == 5
        result.sideA()*.profileId() == next.sideB()
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_WINDOW_CLOSED"
        asAccount(CAPTAIN) { rejected { proposals.regenerate(teamId, match, next.revision()) } } == "PROPOSAL_WINDOW_CLOSED"
        asAccount(CAPTAIN) { rejected { proposals.swap(teamId, match, next.revision(), next.sideA()[0], next.sideB()[0]) } }
                == "PROPOSAL_WINDOW_CLOSED"
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == next
        and: "a committed result stamps the match COMPLETED"
        asAccount(CAPTAIN) { matches.detail(teamId, match).status() } == "COMPLETED"
        historyCount() == 0
    }

    def "a result that wins the race against a competing proposal writer blocks the proposal"() {
        given:
        def squad = squadOf(10)
        def ids = squad.values().toList()
        delivery.paused = true
        UUID match = confirmed(squad.keySet())
        clock.at(UPCOMING.plusHours(2))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def writer = asAccount(CAPTAIN) {
            tx.run({
                assert matches.recordResult(teamId, match, 5, 2, [ids[0]], [ids[1]]).scoreA() == 5
                def pending = pool.submit({
                    asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } }
                } as Callable<String>)
                assert awaitReaction(5000) { waitingForLock("match_result_rating_revision") }
                pending
            } as Supplier)
        }
        def outcome = writer.get(10, TimeUnit.SECONDS)
        delivery.resume()

        then:
        outcome == "PROPOSAL_WINDOW_CLOSED"
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"

        cleanup:
        pool?.shutdownNow()
    }

    def "a roster replacement on a confirmed match retriggers the proposal with the states unchanged"() {
        given: "a confirmed 10-voter match with its first proposal"
        def squad = squadOf(10)
        UUID match = confirmed(squad.keySet())
        def first = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def firstObservation = storedObservation(match)
        def incoming = join("proposal-replacement")

        when: "a squad member is replaced by a current teammate"
        clock.at(FREEZE.plusMinutes(2))
        def out = asAccount(CAPTAIN) { matches.detail(teamId, match).voters().last().profileId() }
        asAccount(CAPTAIN) { matches.replaceRosterMember(teamId, match, out, incoming) }

        then: "match and ballot states stay unchanged"
        asAccount(CAPTAIN) { matches.detail(teamId, match).status() } == "CONFIRMED"
        asAccount(CAPTAIN) { matches.detail(teamId, match).ballotState() } == "CLOSED"
        and: "the close was re-captured and the proposal regenerated from the fresh inputs"
        awaitReaction(5000) {
            def proposal = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
            proposal.generation() == first.generation() + 1
        }
        capture(match).cutoffAt == "2026-09-01T10:02:00Z"
        capture(match).capturedAt == "2026-09-01T10:02:00Z"
        and: "the first qualifying shadow evidence is never rewritten (the stored row)"
        storedObservation(match) == firstObservation
    }

    // --- helpers -----------------------------------------------------------

    def shadowEvidence(UUID match) {
        asAccount(CAPTAIN) { shadow.compare(teamId, match) }
    }

    /** The STORED shadow observation row (the provenance the re-close must
     *  never rewrite) — unlike the compare view, which derives from the
     *  CURRENT proposal. */
    String storedObservation(UUID match) {
        jdbc.queryForObject("SELECT observation::text FROM proposal_shadow_observations WHERE match_id = ?",
                String, match)
    }

    private boolean waitingForLock(String fragment) {
        jdbc.execute("SELECT pg_stat_clear_snapshot()")
        jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE ?)
                """, Boolean, "%${fragment}%".toString())
    }
}
