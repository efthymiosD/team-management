package com.decoupledx.teammanagement.matchsides

/**
 * The member-visible face of the visibility matrix (BV-120/121/122): with the
 * power flag ON every team member reads the server-computed per-side totals —
 * never per-player power, never the balance strip — while a team admin
 * additionally sees per-player power, the strip and the admin caption
 * instant. The bench scenario runs an odd (11-player) confirmed roster
 * through the fill-in confirm flow, the one supported path that yields a
 * 5v5 + bench lineup.
 */
class ProposalPowerIntegrationSpec extends ProposalFixtures {

    /** An 11-player confirmed roster: 5v5 + one bench player in the proposal. */
    UUID confirmedEleven() {
        def squad = squadOf(3)
        UUID match = schedule(squad.keySet())
        clock.at(FREEZE)
        closeAtFreeze()
        def fillers = roster(8).values().toList()
        clock.at(FREEZE.plusMinutes(2))
        asAccount(CAPTAIN) { matches.confirm(teamId, match, fillers, 1) }
        def proposal = null
        assert awaitReaction(5000) {
            proposal = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
            proposal.bench().size() == 1
        }
        match
    }

    def "test_BV-120 a member sees server-computed per-side totals equal to the sums of the players' powers"() {
        given:
        join(MEMBER)
        UUID match = confirmedEleven()

        when:
        def member = asAccount(MEMBER) { proposals.proposal(teamId, match) }

        then: "an unrated roster contributes the configured default per player"
        member.sideA().size() == 5 && member.sideB().size() == 5 && member.bench().size() == 1
        member.totalPowerA() == 5 * 50
        member.totalPowerB() == 5 * 50
        member.totalPowerBench() == 50
    }

    def "test_BV-121 the member payload never exposes per-player power; only the totals carry numbers"() {
        given:
        join(MEMBER)
        UUID match = confirmedEleven()

        when:
        def member = asAccount(MEMBER) { proposals.proposal(teamId, match) }
        def payload = json.readValue(json.writeValueAsString(member), Map)

        then:
        member.strengths().size() == 11
        member.strengths().every { it.power() == null }
        payload.strengths.every { !it.containsKey("power") }
        payload.totalPowerA == 250 && payload.totalPowerB == 250 && payload.totalPowerBench == 50
        and: "the strip stays admin-gated for the member"
        ["balanceScore", "penaltyScore", "powerImbalance", "pairingPenalty", "positionImbalance",
         "sideRotation", "aWins", "draw", "bWins"].every { !payload.containsKey(it) }
    }

    def "test_BV-122 a team admin additionally sees per-player power, the strip and the capture instant"() {
        given:
        join(MEMBER)
        UUID match = confirmedEleven()

        when:
        def admin = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def member = asAccount(MEMBER) { proposals.proposal(teamId, match) }

        then:
        admin.strengths()*.power().unique() == [50]
        admin.totalPowerA() == 250 && admin.totalPowerB() == 250 && admin.totalPowerBench() == 50
        and: "every balance-details component and win probability is populated server-side"
        admin.balanceScore() != null && admin.penaltyScore() != null
        admin.powerImbalance() != null && admin.pairingPenalty() != null
        admin.positionImbalance() != null && admin.sideRotation() != null
        Math.abs((admin.aWins() + admin.draw() + admin.bWins()) - 1.0d) < 1.0E-9
        and: "the admin caption instant is the proposal's capture instant (the close/confirm time)"
        admin.generatedAt() == FREEZE.plusMinutes(2).toInstant()
        and: "the member view of the SAME proposal differs only in the redacted numbers"
        member.totalPowerA() == admin.totalPowerA() && member.totalPowerB() == admin.totalPowerB()
        member.generatedAt() == admin.generatedAt()
        member.balanceScore() == null && member.aWins() == null
    }
}
