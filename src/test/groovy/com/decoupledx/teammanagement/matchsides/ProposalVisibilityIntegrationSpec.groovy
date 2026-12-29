package com.decoupledx.teammanagement.matchsides

import org.springframework.test.context.TestPropertySource

@TestPropertySource(properties = ["app.features.power-score-visible=false", "app.ranking.default-power-score=60"])
class ProposalVisibilityIntegrationSpec extends ProposalFixtures {

    def "test_flag_off_keeps_calculation_and_local_actions_but_only_platform_displays_power"() {
        given:
        join(MEMBER)
        UUID match = confirmed([CAPTAIN, MEMBER])
        clock.at(FREEZE)
        freezeDueBallots()

        when:
        def local = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def member = asAccount(MEMBER) { proposals.proposal(teamId, match) }
        def platform = asAccount(MEMBER, true) { proposals.proposal(teamId, match) }
        def updated = asAccount(CAPTAIN) { proposals.regenerate(teamId, match, local.revision()) }

        then:
        [local, member, updated].every { proposal ->
            proposal.strengths().every { it.power() == null } && proposal.balanceScore() == null && proposal.penaltyScore() == null
        }
        platform.strengths()*.power().unique() == [60]
        platform.balanceScore() == 0
        platform.penaltyScore() == 0
        platform.sideA() == local.sideA()
        platform.sideB() == local.sideB()
        asAccount(FOREIGN, true) { rejected { proposals.proposal(teamId, match) } } == "NOT_TEAM_MEMBER"
    }
}
