package com.decoupledx.teammanagement.matchsides

import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeApi
import com.decoupledx.teammanagement.matchsides.adapter.api.ProposalInfo
import org.springframework.beans.factory.annotation.Autowired
import spock.lang.Unroll

class ActualMatchSidesIntegrationSpec extends ProposalFixtures {

    @Autowired MatchBallotFreezeApi freezes

    def "frozen sides cannot be reported before scheduled end but the same result succeeds at end"() {
        given:
        def squad = roster(2)
        UUID match = confirmed(squad.keySet())
        clock.at(FREEZE)
        freezeDueBallots()
        def draft = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        clock.at(UPCOMING.plusHours(1).minusSeconds(1))

        expect:
        asAccount(CAPTAIN) {
            rejected { matches.recordResult(teamId, match, 2, 1, draft.sideA(), draft.sideB()) }
        } == "MATCH_NOT_ENDED"
        asAccount(CAPTAIN) { rejected { matches.result(teamId, match) } } == "RESULT_NOT_FOUND"
        matches.actualSideHistory(teamId, squad.values().toList()).isEmpty()

        when:
        clock.at(UPCOMING.plusHours(1))
        def saved = asAccount(CAPTAIN) {
            matches.recordResult(teamId, match, 2, 1, draft.sideA(), draft.sideB())
        }

        then:
        [saved.scoreA(), saved.scoreB()] == [2, 1]
        saved.sideA()*.profileId() == draft.sideA()
        saved.sideB()*.profileId() == draft.sideB()
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == draft
        draft.state() == "DRAFT"
    }

    @Unroll
    def "an invalid actual lineup (#invalid) leaves no result or proposal closure"() {
        given:
        def squad = roster(2)
        def ids = squad.values().toList()
        UUID removed = join(MEMBER)
        asAccount(CAPTAIN) { teams.removeMember(teamId, removed) }
        UUID otherTeam = team("Different squad", FOREIGN)
        UUID foreign = join("outside-player", otherTeam, FOREIGN)
        UUID match = confirmed(squad.keySet())
        delivery.paused = true
        clock.at(FREEZE)
        freezeDueBallots()
        clock.at(UPCOMING.plusHours(1))
        Map options = [
                foreign: [[foreign], [ids[1]], 0],
                removed: [[removed], [ids[1]], 0],
                duplicate: [[ids[1]], [ids[1]], 0],
                empty: [[], [ids[1]], 0],
                negative: [[ids[0]], [ids[1]], -1],
                excessive: [[ids[0]], [ids[1]], Integer.MAX_VALUE]
        ]
        def (a, b, guests) = options[invalid]

        expect:
        asAccount(CAPTAIN) { rejected { matches.recordResult(teamId, match, 3, 0, a, b, guests, 0) } } == error
        asAccount(CAPTAIN) { rejected { matches.result(teamId, match) } } == "RESULT_NOT_FOUND"
        matches.actualSideHistory(teamId, ids).isEmpty()
        asAccount(CAPTAIN) { proposals.propose(teamId, match).state() } == "DRAFT"

        where:
        invalid     | error
        "foreign"   | "RESULT_SIDES_INVALID"
        "removed"   | "RESULT_SIDES_INVALID"
        "duplicate" | "RESULT_PARTICIPANT_DUPLICATED"
        "empty"     | "RESULT_SIDES_INVALID"
        "negative"  | "RESULT_SIDES_INVALID"
        "excessive" | "RESULT_SIDES_INVALID"
    }

    def "claimed and unclaimed replacements receive named credit without changing the freeze or proposal"() {
        given:
        def squad = roster(4)
        UUID claimed = join(MEMBER)
        def pending = asAccount(CAPTAIN) {
            teams.registerMember(teamId, "Pending replacement", "+48 600 000 000", null, null, null)
        }
        assert pending.accountId() == null
        UUID match = confirmed(squad.keySet())
        clock.at(FREEZE)
        freezeDueBallots()
        def frozen = freezes.frozenRoster(teamId, match).orElseThrow()
        def draft = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        UUID playedA = draft.sideA()[0]
        UUID playedB = draft.sideB()[0]
        def actualA = [playedA, claimed, pending.profileId()]
        def allIds = squad.values().toList() + [claimed, pending.profileId()]
        clock.at(UPCOMING.plusHours(1))

        when:
        def result = asAccount(CAPTAIN) {
            matches.recordResult(teamId, match, 3, 1, actualA, [playedB], 0, 3)
        }
        ratings.refresh()
        def published = ratings.currentRatings(allIds).ratings().collectEntries { [(it.profileId()): it.ratedAppearances()] }

        then:
        frozen.roster()*.profileId().toSet() == squad.values().toSet()
        result.sideA()*.profileId().toSet() == actualA.toSet()
        result.sideA().find { it.profileId() == pending.profileId() }.fullName() == pending.fullName()
        result.sideA().find { it.profileId() == playedA }.fullName() ==
                frozen.roster().find { it.profileId() == playedA }.fullName()
        result.sideB()*.profileId() == [playedB]
        [result.guestsA(), result.guestsB(), result.headcountA(), result.headcountB()] == [1, 3, 4, 4]
        [result.scoreA(), result.scoreB()] == [3, 1]
        def actual = actualA + playedB
        published.findAll { it.value > 0 } == actual.collectEntries { [(it): 1L] }
        awaitReaction(5000) {
            def rows = profiles.careerStats(teamId, allIds)
            rows*.profileId().toSet() == actual.toSet() &&
                    rows.every { it.games() == 1 && it.wins() == (it.profileId() == playedB ? 0 : 1) }
        }

        when:
        def edited = asAccount(CAPTAIN) { matches.editResult(teamId, match, 1, 3, result.version()) }
        def read = asAccount(CAPTAIN) { matches.result(teamId, match) }
        asAccount(CAPTAIN) { matches.deleteResult(teamId, match) }

        then:
        [read.scoreA(), read.scoreB(), read.version()] == [1, 3, result.version() + 1]
        edited == read
        read.sideA().toSet() == result.sideA().toSet()
        read.sideB() == result.sideB()
        [read.guestsA(), read.guestsB()] == [1, 3]
        freezes.frozenRoster(teamId, match).orElseThrow() == frozen
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == draft
        asAccount(CAPTAIN) { rejected { matches.result(teamId, match) } } == "RESULT_NOT_FOUND"
    }

    def "future proposals use only actual pair and rotation counts and keep them pinned across deletion"() {
        given:
        def squad = roster(4)
        def ids = squad.values().toList()
        UUID played = confirmed(squad.keySet())
        UUID beforeEdit = schedule(squad.keySet(), 10, UPCOMING.plusDays(2))
        UUID afterEdit = schedule(squad.keySet(), 10, UPCOMING.plusDays(3))
        UUID afterDelete = schedule(squad.keySet(), 10, UPCOMING.plusDays(4))
        asAccount(CAPTAIN) {
            [beforeEdit, afterEdit, afterDelete].each { matches.confirm(teamId, it) }
        }
        UUID otherTeam = team("Other history", FOREIGN)
        squad.keySet().each { join(it, otherTeam, FOREIGN) }
        clock.at(FREEZE)
        freezeDueBallots()
        def ignored = asAccount(CAPTAIN) { proposals.proposal(teamId, played) }
        def a = [ignored.sideA()[0], ignored.sideB()[0]]
        def b = [ignored.sideB()[1]]
        clock.at(UPCOMING.plusHours(1))

        expect:
        matches.actualSideHistory(teamId, ids).isEmpty()

        when:
        def saved = asAccount(CAPTAIN) { matches.recordResult(teamId, played, 3, 1, a, b, 0, 1) }
        def history = matches.actualSideHistory(teamId, ids)
        UUID unused = (ids - a - b).first()
        def orientation = b + unused
        def pinned = atFreeze(beforeEdit, 2)
        def aligned = orient(pinned, a)

        then:
        history.findAll { it.teammateId() != null }.collect {
            [[it.profileId(), it.teammateId()].toSet(), it.together()]
        } == [[a.toSet(), 1L]]
        history.findAll { it.teammateId() == null }.collectEntries {
            [(it.profileId()): [it.onA(), it.onB()]]
        } == [(a[0]): [1, 0], (a[1]): [1, 0], (b[0]): [0, 1]]
        matches.actualSideHistory(otherTeam, ids).isEmpty()
        aligned.penaltyScore() == 16

        when:
        asAccount(CAPTAIN) { matches.editResult(teamId, played, 0, 2, saved.version()) }
        def following = orient(atFreeze(afterEdit, 3), a)

        then:
        matches.actualSideHistory(teamId, ids) == history
        following.penaltyScore() == 16

        when:
        asAccount(CAPTAIN) { matches.deleteResult(teamId, played) }
        def reversedPinned = orient(aligned, orientation)
        def fresh = orient(atFreeze(afterDelete, 4), a)

        then:
        matches.actualSideHistory(teamId, ids).isEmpty()
        reversedPinned.penaltyScore() == 10
        fresh.penaltyScore() == 0
        asAccount(CAPTAIN) { proposals.proposal(teamId, played) } == ignored
    }

    private ProposalInfo atFreeze(UUID match, int days) {
        ratings.refresh()
        clock.at(FREEZE.plusDays(days))
        freezeDueBallots()
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
    }

    private ProposalInfo orient(ProposalInfo proposal, List<UUID> sideA) {
        while (proposal.sideA().toSet() != sideA.toSet()) {
            UUID leaving = (proposal.sideA() - sideA).first()
            UUID entering = (sideA - proposal.sideA()).first()
            proposal = asAccount(CAPTAIN) {
                proposals.swap(teamId, proposal.matchId(), proposal.revision(), leaving, entering)
            }
        }
        proposal
    }
}
