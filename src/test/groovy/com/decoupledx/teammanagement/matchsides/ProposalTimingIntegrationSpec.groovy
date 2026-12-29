package com.decoupledx.teammanagement.matchsides

import org.springframework.test.context.TestPropertySource

@TestPropertySource(properties = "app.match.ballot-freeze.lead=30s")
class ProposalTimingIntegrationSpec extends ProposalFixtures {

    def "configured cutoff closes ballots before the worker and kickoff stops even a timely event"() {
        given:
        join(MEMBER)
        UUID match = confirmed([CAPTAIN, MEMBER])
        def cutoff = UPCOMING.minusSeconds(30)
        clock.at(cutoff.minusSeconds(1))

        when:
        asAccount(MEMBER) { matches.optOut(teamId, match) }
        asAccount(MEMBER) { matches.optIn(teamId, match) }
        asAccount(CAPTAIN) { matches.confirm(teamId, match) }
        clock.at(cutoff)

        then:
        asAccount(MEMBER) { rejected { matches.optOut(teamId, match) } } == "VOTING_CLOSED"
        asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"

        when:
        delivery.paused = true
        freezeDueBallots()
        clock.at(UPCOMING.minusNanos(nanosBeforeKickoff))
        delivery.resume()

        then:
        if (nanosBeforeKickoff > 0) {
            assert asAccount(CAPTAIN) { proposals.proposal(teamId, match).kickoffAt() } == UPCOMING.toInstant()
            assert capture(match).cutoffAt == cutoff.toInstant().toString()
        } else {
            assert asAccount(CAPTAIN) { rejected { proposals.proposal(teamId, match) } } == "PROPOSAL_NOT_FOUND"
        }

        where:
        nanosBeforeKickoff << [1, 0]
    }
}
