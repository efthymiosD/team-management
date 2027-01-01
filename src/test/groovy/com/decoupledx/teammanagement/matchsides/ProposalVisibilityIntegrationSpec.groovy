package com.decoupledx.teammanagement.matchsides

import org.springframework.test.context.TestPropertySource

/**
 * The power-blind face of the visibility matrix (BV-123/BV-124): with
 * `app.features.power-score-visible=false` local viewers get structure only,
 * while a platform administrator still receives per-player powers, the side
 * totals and the balance-details strip. Runs against the member-gated read
 * (the exact call the proposal REST endpoint delegates to); the JSON shape
 * pins prove the NON_NULL payload keeps the numbers off the wire.
 */
@TestPropertySource(properties = ["app.features.power-score-visible=false", "app.ranking.default-power-score=60"])
class ProposalVisibilityIntegrationSpec extends ProposalFixtures {

    def "test_BV-123 the flag-OFF proposal is structure-only for team members and team admins"() {
        given:
        join(MEMBER)
        UUID match = confirmed([CAPTAIN, MEMBER])

        when:
        def local = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def member = asAccount(MEMBER) { proposals.proposal(teamId, match) }
        def payload = json.readValue(json.writeValueAsString(member), Map)

        then:
        [local, member].every { proposal ->
            proposal.strengths().every { it.power() == null } &&
                    proposal.balanceScore() == null && proposal.penaltyScore() == null &&
                    proposal.totalPowerA() == null && proposal.totalPowerB() == null && proposal.totalPowerBench() == null &&
                    proposal.powerImbalance() == null && proposal.pairingPenalty() == null &&
                    proposal.positionImbalance() == null && proposal.sideRotation() == null &&
                    proposal.aWins() == null && proposal.draw() == null && proposal.bWins() == null
        }
        and: "the public payload carries none of the numbers (NON_NULL keeps them off the wire)"
        ["totalPowerA", "totalPowerB", "totalPowerBench", "powerImbalance", "pairingPenalty",
         "positionImbalance", "sideRotation", "aWins", "draw", "bWins"].every { !payload.containsKey(it) }
        payload.strengths.every { !it.containsKey("power") }
        asAccount(FOREIGN, true) { rejected { proposals.proposal(teamId, match) } } == "NOT_TEAM_MEMBER"
    }

    def "test_BV-124 a platform administrator bypasses the power-blind flag: per-player, totals and strip"() {
        given:
        join(MEMBER)
        UUID match = confirmed([CAPTAIN, MEMBER])
        def local = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }

        when:
        def platform = asAccount(MEMBER, true) { proposals.proposal(teamId, match) }
        def updated = asAccount(CAPTAIN) { proposals.regenerate(teamId, match, local.revision()) }
        def platformNext = asAccount(MEMBER, true) { proposals.proposal(teamId, match) }

        then:
        platform.strengths()*.power().unique() == [60]
        platform.totalPowerA() == 60 * platform.sideA().size()
        platform.totalPowerB() == 60 * platform.sideB().size()
        platform.totalPowerBench() == null
        platform.balanceScore() == 0
        platform.penaltyScore() == 0
        platform.powerImbalance() != null && platform.pairingPenalty() != null
        platform.positionImbalance() != null && platform.sideRotation() != null
        Math.abs((platform.aWins() + platform.draw() + platform.bWins()) - 1.0d) < 1.0E-9
        platform.sideA() == local.sideA()
        platform.sideB() == local.sideB()
        and: "the bypass covers the regenerated proposal too"
        platformNext.totalPowerA() == platform.totalPowerA()
        platformNext.totalPowerB() == platform.totalPowerB()
        platformNext.strengths()*.power().unique() == [60]
        platformNext.powerImbalance() != null
    }
}
