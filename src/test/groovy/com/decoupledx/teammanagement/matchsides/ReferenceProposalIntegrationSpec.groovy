package com.decoupledx.teammanagement.matchsides

import com.decoupledx.teammanagement.TeamManagementApplication
import com.decoupledx.teammanagement.match.adapter.api.MatchApi
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeApi
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.matchsides.adapter.api.MatchSidesApi
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowComparisonService
import com.decoupledx.teammanagement.testinfra.JwtSupport
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.scheduling.config.ScheduledTaskHolder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

import java.time.OffsetDateTime
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

import static com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition.ATTACKER
import static com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition.GK
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class ReferenceProposalIntegrationSpec extends ProposalFixtures {

    @Autowired MatchRatingFactsApi facts
    @Autowired ShadowComparisonService shadow

    def "committed freeze creates one default proposal and repeat delivery leaves it and its evidence intact"() {
        given:
        def squad = roster(5)
        UUID match = confirmed(squad.keySet())
        clock.at(FREEZE.minusNanos(1))

        when:
        freezeDueBallots()

        then:
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"

        when:
        clock.at(FREEZE)
        freezeDueBallots()
        def draft = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def inputs = capture(match)
        def evidence = asAccount(CAPTAIN) { shadow.compare(teamId, match) }
        def pool = Executors.newFixedThreadPool(2)
        (1..2).collect { pool.submit({ redeliver(match) } as Runnable) }.each { it.get(10, TimeUnit.SECONDS) }

        then:
        draft.state() == "DRAFT"
        draft.proposedBy() == null
        draft.revision() == 0
        [draft.sideA().size(), draft.sideB().size(), draft.bench().size()] == [2, 2, 1]
        (draft.sideA() + draft.sideB() + draft.bench()).toSet() == squad.values().toSet()
        draft.strengths()*.power().unique() == [50]
        capture(match) == inputs
        evidence.status() == "CAPTURED"
        asAccount(CAPTAIN) { shadow.compare(teamId, match) } == evidence
        inputs.origin == "AUTOMATIC"
        inputs.capturedAt == FREEZE.toInstant().toString()
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == draft
        historyCount() == 0

        cleanup:
        pool?.shutdownNow()
    }

    def "rolling back a freeze cannot publish a draft or make manual generation available"() {
        given:
        UUID match = confirmed(roster(2).keySet())
        clock.at(FREEZE)

        when:
        tx.run({
            freezeDueBallots()
            throw new IllegalStateException("rollback test")
        } as Runnable)

        then:
        thrown(IllegalStateException)
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_INPUTS_UNAVAILABLE"
        asAccount(CAPTAIN) { shadow.compare(teamId, match).status() } == "MISSING"

        when:
        freezeDueBallots()

        then:
        asAccount(CAPTAIN) { proposals.proposal(teamId, match).revision() } == 0
    }

    def "earlier ballot close applies and tournament ballots lock independently of proposal processing"() {
        given:
        join(MEMBER)
        UUID early = schedule([CAPTAIN, MEMBER], 10, UPCOMING, "TWO_HOURS")
        asAccount(CAPTAIN) { matches.confirm(teamId, early) }
        UUID tournament = confirmed([CAPTAIN, MEMBER], size)

        when:
        clock.at(FREEZE.minusHours(1))

        then:
        asAccount(MEMBER) { rejected { matches.optOut(teamId, early) } } == "VOTING_CLOSED"

        when:
        clock.at(FREEZE)

        then:
        asAccount(MEMBER) { rejected { matches.optOut(teamId, tournament) } } == "VOTING_CLOSED"
        asAccount(CAPTAIN) { rejected { matches.optIn(teamId, tournament) } } == "VOTING_CLOSED"
        asAccount(CAPTAIN) { rejected { matches.changeTeamSize(teamId, tournament, 10) } } == "VOTING_CLOSED"

        when:
        freezeDueBallots()

        then:
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, tournament) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, tournament) } } == "PROPOSAL_INPUTS_UNAVAILABLE"
        asAccount(CAPTAIN) { matches.detail(teamId, tournament).participantCount() } == 2
        asAccount(CAPTAIN) { proposals.proposal(teamId, early).strengths().size() } == 2

        where:
        size << [15, 18]
    }

    def "a one player roster can lock without generating sides"() {
        given:
        UUID match = confirmed([CAPTAIN])
        clock.at(FREEZE)

        when:
        freezeDueBallots()

        then:
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_INPUTS_UNAVAILABLE"
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
    }

    def "automatic delivery honors the inclusive tolerance and any first attempt after it stays manual only"() {
        given:
        def squad = roster(2)
        UUID match = confirmed(squad.keySet())
        delivery.paused = true
        clock.at(FREEZE)
        freezeDueBallots()

        when:
        clock.at(FREEZE.plusMinutes(1).plusNanos(delay))
        delivery.resume()

        then:
        if (delay == 0) {
            assert asAccount(CAPTAIN) { proposals.proposal(teamId, match).proposedBy() } == null
            assert capture(match).capturedAt == FREEZE.plusMinutes(1).toInstant().toString()
            assert asAccount(CAPTAIN) { shadow.compare(teamId, match).status() } == "CAPTURED"
        } else {
            assert asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
            assert asAccount(CAPTAIN) { shadow.compare(teamId, match).status() } == "LATE"
        }

        where:
        delay << [0, 1]
    }

    def "a delayed event at kickoff cannot publish while authorized manual recovery records real provenance"() {
        given:
        def squad = roster(2)
        UUID match = confirmed(squad.keySet())
        delivery.paused = true
        clock.at(FREEZE)
        freezeDueBallots()
        clock.at(UPCOMING)

        when:
        delivery.resume()

        then:
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(squad.keySet().first()) { rejected { proposals.propose(teamId, match) } } == "NOT_TEAM_ADMIN"
        asAccount(FOREIGN) { rejected { proposals.propose(teamId, match) } } == "NOT_TEAM_MEMBER"

        when:
        def draft = asAccount(CAPTAIN) { proposals.propose(teamId, match) }
        def inputs = capture(match)
        redeliver(match)

        then:
        draft.proposedBy() == captain
        inputs.origin == "MANUAL"
        inputs.capturedAt == UPCOMING.toInstant().toString()
        asAccount(CAPTAIN) {
            def evidence = shadow.compare(teamId, match)
            assert evidence.status() == "LATE"
            assert evidence.manualCapturedAt() == UPCOMING.toInstant()
            assert evidence.selection() == null && evidence.paired() == null
            true
        }
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == draft
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_EDIT_CONFLICT"
    }

    def "an event delayed by the rating guard cannot backdate automatic capture"() {
        given:
        UUID match = confirmed(roster(2).keySet())
        delivery.paused = true
        clock.at(FREEZE)
        freezeDueBallots()
        def pool = Executors.newSingleThreadExecutor()

        when:
        def worker = tx.run({
            facts.lockRevision()
            def pending = pool.submit({ delivery.resume() } as Runnable)
            assert awaitReaction(5000) { waitingForLock("match_result_rating_revision") }
            clock.at(FREEZE.plusSeconds(61))
            pending
        } as Supplier)
        worker.get(10, TimeUnit.SECONDS)

        then:
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { proposals.propose(teamId, match).proposedBy() } == captain
        capture(match).origin == "MANUAL"

        cleanup:
        pool?.shutdownNow()
    }

    def "stale ratings skip the event and refreshing them only enables a later manual action"() {
        given:
        def squad = roster(2)
        def ids = squad.values().toList()
        UUID earlier = schedule(squad.keySet(), 10, FREEZE.minusHours(1))
        UUID match = confirmed(squad.keySet())
        delivery.paused = true
        clock.at(FREEZE)
        asAccount(CAPTAIN) { matches.recordResult(teamId, earlier, 3, 1, [ids[0]], [ids[1]]) }
        freezeDueBallots()

        when:
        delivery.deliverLatest()

        then:
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "RATINGS_NOT_CURRENT"

        when:
        clock.at(FREEZE.plusSeconds(10))
        delivery.resume()
        redeliver(match)

        then:
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"

        when:
        asAccount(CAPTAIN) { proposals.propose(teamId, match) }

        then:
        capture(match).origin == "MANUAL"
        capture(match).capturedAt == FREEZE.plusSeconds(10).toInstant().toString()
        capture(match).publication.source.resultRevision == 1
        asAccount(CAPTAIN) {
            def evidence = shadow.compare(teamId, match)
            assert evidence.status() == "STALE"
            assert evidence.manualCapturedAt() == FREEZE.plusSeconds(10).toInstant()
            assert evidence.selection() == null && evidence.paired() == null
            true
        }
    }

    def "manual creation can win a pending event and revisions keep pinned inputs without finalization"() {
        given:
        def squad = roster(5)
        String player = squad.keySet().first()
        asAccount(player) { profiles.applyMyProfile("Test player", "+48123456789", null, "PL", [GK, ATTACKER]) }
        UUID match = confirmed(squad.keySet())
        delivery.paused = true
        clock.at(FREEZE)
        freezeDueBallots()
        def first = asAccount(CAPTAIN) { proposals.propose(teamId, match) }
        def inputs = capture(match)
        delivery.resume()
        asAccount(player) { profiles.applyMyProfile("Test player", "+48123456789", null, "PL", [ATTACKER]) }
        clock.at(UPCOMING.plusMinutes(5))

        when:
        def swapped = asAccount(CAPTAIN) {
            proposals.swap(teamId, match, first.revision(), first.sideA().first(), first.bench().first())
        }
        def regenerated = asAccount(CAPTAIN) { proposals.regenerate(teamId, match, swapped.revision()) }

        then:
        swapped.seed() == first.seed()
        swapped.sideA().contains(first.bench().first())
        swapped.bench() == [first.sideA().first()]
        [swapped.sideA().size(), swapped.sideB().size(), swapped.bench().size()] == [2, 2, 1]
        regenerated.revision() == first.revision() + 2
        regenerated.seed() != first.seed()
        regenerated.strengths() == first.strengths()
        regenerated.strengths().find { it.profileId() == squad[player] }.preferredPositions() == [GK, ATTACKER]
        capture(match) == inputs
        asAccount(CAPTAIN) { shadow.compare(teamId, match).status() } == "MANUAL_ONLY"
        asAccount(CAPTAIN) { rejected { proposals.regenerate(teamId, match, first.revision()) } } == "PROPOSAL_EDIT_CONFLICT"
        asAccount(CAPTAIN) { rejected { proposals.finalizeProposal(teamId, match, regenerated.revision()) } } == "PROPOSAL_FINALIZATION_RETIRED"
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == regenerated
        historyCount() == 0
    }

    def "application configuration disables all proposal writes without blocking reads freezes or results and restart does not backfill"() {
        given:
        UUID member = join(MEMBER)
        UUID other = team("Different squad", FOREIGN)
        UUID existing = confirmed([CAPTAIN, MEMBER])
        def reportableKickoff = FREEZE.plusHours(2)
        def reportableEnd = reportableKickoff.plusHours(1)
        UUID reportable = schedule([CAPTAIN, MEMBER], 10, reportableKickoff)
        UUID skipped = schedule([CAPTAIN, MEMBER], 10, reportableEnd.plusHours(1))
        asAccount(CAPTAIN) {
            matches.confirm(teamId, reportable)
            matches.confirm(teamId, skipped)
        }
        clock.at(FREEZE)
        freezeDueBallots()
        def draft = asAccount(CAPTAIN) { proposals.proposal(teamId, existing) }
        def inputs = capture(existing)
        def disabled = startWithProposalFlag(false, reportableEnd)
        def disabledMatches = disabled.getBean(MatchApi)
        def disabledProposals = disabled.getBean(MatchSidesApi)
        def disabledShadow = disabled.getBean(ShadowComparisonService)

        when:
        freezeDueBallots(disabled.getBean(ScheduledTaskHolder))

        then:
        awaitReaction(5000) { jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0 }
        disabled.getBean(MatchBallotFreezeApi).frozenRoster(teamId, skipped).orElseThrow().roster()*.profileId().toSet() ==
                [captain, member].toSet()
        asAccount(MEMBER) { rejected { disabledMatches.optOut(teamId, skipped) } } == "VOTING_CLOSED"
        asAccount(CAPTAIN) { rejected { disabledProposals.proposal(teamId, skipped) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { rejected { disabledProposals.propose(teamId, skipped) } } == "PROPOSALS_DISABLED"
        asAccount(CAPTAIN) { disabledShadow.compare(teamId, skipped).status() } == "DISABLED"
        asAccount(MEMBER) { rejected { disabledProposals.propose(teamId, skipped) } } == "NOT_TEAM_ADMIN"
        asAccount(CAPTAIN) { rejected { disabledProposals.regenerate(teamId, existing, draft.revision()) } } == "PROPOSALS_DISABLED"
        asAccount(CAPTAIN) {
            rejected { disabledProposals.swap(teamId, existing, draft.revision(), draft.sideA().first(), draft.sideB().first()) }
        } == "PROPOSALS_DISABLED"
        asAccount(CAPTAIN) { disabledProposals.proposal(teamId, existing) } == draft
        asAccount(MEMBER) { disabledProposals.proposal(teamId, existing).strengths().every { it.power() == null } }
        asAccount(FOREIGN) { rejected { disabledProposals.proposal(teamId, existing) } } == "NOT_TEAM_MEMBER"
        asAccount(FOREIGN) { rejected { disabledProposals.proposal(other, existing) } } == "PROPOSAL_NOT_FOUND"

        when:
        def result = asAccount(CAPTAIN) { disabledMatches.recordResult(teamId, reportable, 3, 1, [captain], [], 0, 1) }
        def mvc = MockMvcBuilders.webAppContextSetup(disabled as WebApplicationContext).apply(springSecurity()).build()
        def oldRoute = "/api/teams/${teamId}/proposal-setting"

        then:
        result.scoreA() == 3
        result.sideA()*.profileId() == [captain]
        result.sideB().isEmpty()
        result.guestsB() == 1
        asAccount(CAPTAIN) { rejected { disabledProposals.proposal(teamId, reportable) } } == "PROPOSAL_NOT_FOUND"
        mvc.perform(get(oldRoute).with(JwtSupport.account(CAPTAIN))).andExpect(status().isNotFound())
        mvc.perform(put(oldRoute).with(JwtSupport.account(CAPTAIN)).contentType("application/json")
                .content('{"enabled":true}')).andExpect(status().isNotFound())
        awaitReaction(5000) { jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0 }

        when:
        disabled.close()
        def enabled = startWithProposalFlag(true, reportableEnd.plusSeconds(15))
        def restarted = enabled.getBean(MatchSidesApi)
        def restartedShadow = enabled.getBean(ShadowComparisonService)
        freezeDueBallots(enabled.getBean(ScheduledTaskHolder))
        clock.at(reportableEnd.plusSeconds(15))
        redeliver(skipped)

        then:
        awaitReaction(5000) { jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0 }
        asAccount(CAPTAIN) { rejected { restarted.proposal(teamId, skipped) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) { restarted.proposal(teamId, existing) } == draft
        capture(existing) == inputs
        asAccount(CAPTAIN) { restarted.propose(teamId, skipped).proposedBy() } == captain
        asAccount(CAPTAIN) {
            def evidence = restartedShadow.compare(teamId, skipped)
            assert evidence.status() == "DISABLED"
            assert evidence.manualCapturedAt() == reportableEnd.plusSeconds(15).toInstant()
            assert evidence.selection() == null && evidence.paired() == null
            true
        }
        historyCount() == 0

        cleanup:
        enabled?.close()
        disabled?.close()
    }

    private ConfigurableApplicationContext startWithProposalFlag(boolean enabled, OffsetDateTime now) {
        new SpringApplicationBuilder(TeamManagementApplication).run(
                "--server.port=0",
                "--app.security.issuer-uri=",
                "--app.clock.fixed-instant=${now.toInstant()}".toString(),
                "--APP_FEATURES_PROPOSALS_ENABLED=${enabled}".toString(),
                "--app.match.ballot-freeze.worker-initial-delay=PT24H",
                "--app.uploads.dir=${TEST_UPLOADS_DIR}".toString(),
                "--spring.datasource.url=${POSTGRES.jdbcUrl}".toString(),
                "--spring.datasource.username=${POSTGRES.username}".toString(),
                "--spring.datasource.password=${POSTGRES.password}".toString())
    }

    def "concurrent edits of one revision yield one replacement and a stale conflict"() {
        given:
        UUID match = confirmed(roster(4).keySet())
        clock.at(FREEZE)
        freezeDueBallots()
        def first = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def pool = Executors.newFixedThreadPool(2)

        when:
        def outcomes = (1..2).collect {
            pool.submit({
                asAccount(CAPTAIN) { rejected { proposals.regenerate(teamId, match, first.revision()) } }
            } as Callable<String>)
        }.collect { it.get(10, TimeUnit.SECONDS) }

        then:
        outcomes.count(null) == 1
        outcomes.count("PROPOSAL_EDIT_CONFLICT") == 1
        asAccount(CAPTAIN) { proposals.proposal(teamId, match).revision() } == first.revision() + 1
        historyCount() == 0

        cleanup:
        pool?.shutdownNow()
    }

    def "rolled back results leave edits open but committed results and later deletion never reopen them"() {
        given:
        UUID match = confirmed(roster(2).keySet())
        clock.at(FREEZE)
        freezeDueBallots()
        def first = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        clock.at(UPCOMING.plusHours(2))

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
        historyCount() == 0
    }

    def "when the result commits ahead of a competing proposal writer the writer loses even without a proposal"() {
        given:
        def squad = roster(2)
        def ids = squad.values().toList()
        UUID match = confirmed(squad.keySet())
        delivery.paused = true
        clock.at(FREEZE)
        freezeDueBallots()
        clock.at(UPCOMING.plusHours(2))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def writer = asAccount(CAPTAIN) {
            tx.run({
                assert matches.recordResult(teamId, match, 5, 2, [ids[0]], [ids[1]]).scoreA() == 5
                def pending = pool.submit({ asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } } as Callable<String>)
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

    def "a proposal that wins the match lock still allows the competing result to commit"() {
        given:
        UUID match = confirmed(roster(2).keySet())
        clock.at(FREEZE)
        freezeDueBallots()
        def first = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        clock.at(UPCOMING.plusHours(2))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def writes = asAccount(CAPTAIN) {
            tx.run({
                def proposal = proposals.regenerate(teamId, match, first.revision())
                def result = pool.submit({
                    asAccount(CAPTAIN) { matches.recordResult(teamId, match, 4, 1, proposal.sideA(), proposal.sideB()) }
                } as Callable)
                assert awaitReaction(5000) { waitingForLock("update matches") }
                [proposal, result]
            } as Supplier)
        }
        def replacement = writes[0]
        def recorded = writes[1].get(10, TimeUnit.SECONDS)

        then:
        recorded.scoreA() == 4
        recorded.sideA()*.profileId() == replacement.sideA()
        recorded.sideB()*.profileId() == replacement.sideB()
        replacement.state() == "DRAFT"
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == replacement
        asAccount(CAPTAIN) { rejected { proposals.regenerate(teamId, match, replacement.revision()) } } == "PROPOSAL_WINDOW_CLOSED"
        historyCount() == 0

        cleanup:
        pool?.shutdownNow()
    }

    private boolean waitingForLock(String fragment) {
        jdbc.execute("SELECT pg_stat_clear_snapshot()")
        jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE ?)
                """, Boolean, "%${fragment}%".toString())
    }

    def "unconfirmed and late confirmed matches keep result fallback but never get retroactive proposals"() {
        given:
        def squad = roster(2)
        def ids = squad.values().toList()
        UUID match = schedule(squad.keySet())
        clock.at(FREEZE)
        if (lateConfirm) {
            asAccount(CAPTAIN) { matches.confirm(teamId, match) }
        }
        freezeDueBallots()

        expect:
        asAccount(CAPTAIN) { rejected { proposals.propose(teamId, match) } } == "PROPOSAL_INPUTS_UNAVAILABLE"

        when:
        clock.at(UPCOMING.plusHours(2))
        def saved = asAccount(CAPTAIN) { matches.recordResult(teamId, match, 3, 2, [ids[0]], [ids[1]]) }

        then:
        saved.scoreB() == 2
        saved.sideA()*.profileId() == [ids[0]]
        saved.sideB()*.profileId() == [ids[1]]
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        asAccount(CAPTAIN) {
            def evidence = shadow.compare(teamId, match)
            assert evidence.status() == "MISSING" && evidence.resultAvailable()
            assert evidence.paired() == null
            true
        }

        where:
        lateConfirm << [true, false]
    }
}
