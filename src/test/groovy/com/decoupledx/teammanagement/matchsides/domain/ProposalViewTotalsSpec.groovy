package com.decoupledx.teammanagement.matchsides.domain

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalEvaluationDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalGenerationDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalScoreDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalViewDataValue
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingForecastInfo
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingSourceInfo
import java.time.Instant
import spock.lang.Specification

/**
 * FEAT-004 ST-01 domain corners that integration fixtures cannot pin exactly:
 * side-total rounding parity with per-player rounding and the totals/strip
 * gate separation inside ProposalViewsService.view (pure records, no Spring).
 */
class ProposalViewTotalsSpec extends Specification {

    private static final Instant CAPTURED = Instant.parse("2026-09-01T10:00:00Z")
    private static final Instant CREATED = Instant.parse("2026-09-01T09:00:00Z")

    UUID id(String tag) { UUID.nameUUIDFromBytes(tag.bytes) }

    ProposalStrengthDataValue strength(String tag, double power) {
        new ProposalStrengthDataValue(id(tag), null, tag, null, power,
                new RatingEstimateInfo(25d, 8.33d), false, [])
    }

    ProposalViewDataValue view(boolean powerVisible, ProposalViewer viewer,
            List<ProposalStrengthDataValue> strengths, Instant generatedAt = CAPTURED) {
        var lineup = new ProposalLineupDataValue([id("a1"), id("a2")], [id("b1")], [id("z1")])
        var score = new ProposalScoreDataValue(new BigDecimal("1.5"), 3L, 2, 7L, 9L, new BigDecimal("8.5"))
        var forecast = new RatingForecastInfo(0.5d, 0.2d, 0.3d)
        var evaluation = new ProposalEvaluationDataValue(score, forecast)
        var state = new ProposalStateDataValue(id("state"), id("team"), id("match"), 0, 0L,
                null, CREATED, null, null, null, null, null, lineup, evaluation)
        var generation = new ProposalGenerationDataValue(0, 42L, "F-P16-v1",
                new RatingPublicationInfo(1L, new RatingSourceInfo(1L, 1L, "m1", "e1")),
                CAPTURED.plusSeconds(3600), 4, generatedAt, null,
                new ProposalHistoryDataValue([], []), lineup, evaluation)
        new ProposalViewsService(null, null, powerVisible).view(viewer, state, generation, strengths)
    }

    def "side totals sum the ROUNDED per-player powers — parity with the chips, never a rounded raw sum"() {
        given: "two Side A players whose raw powers round DOWN individually but UP as a raw sum"
        def strengths = [strength("a1", 20.4d), strength("a2", 20.4d), strength("b1", 15d), strength("z1", 12d)]

        expect:
        def member = view(true, new ProposalViewer(id("me"), false, Set.of()), strengths)
        member.totalPowerA() == 20 + 20          // round(20.4)+round(20.4), not round(40.8)=41
        member.totalPowerB() == 15
        member.totalPowerBench() == 12
    }

    def "totals are member-visible under the flag while per-player power stays redacted"() {
        given:
        def strengths = [strength("a1", 20.4d), strength("a2", 20.4d), strength("b1", 15d), strength("z1", 12d)]

        when:
        def member = view(true, new ProposalViewer(id("me"), false, Set.of()), strengths)

        then: "the member's totals ride the flag, NOT the admin power scope"
        member.totalPowerA() == 40 && member.totalPowerB() == 15 && member.totalPowerBench() == 12
        member.strengths()*.power() == [null, null, null, null]
        and: "the strip rides the same gate as balanceScore — still admin-only"
        member.balanceScore() == null && member.penaltyScore() == null
        member.powerImbalance() == null && member.pairingPenalty() == null
        member.positionImbalance() == null && member.sideRotation() == null
        member.aWins() == null && member.draw() == null && member.bWins() == null
    }

    def "an admin sees per-player power, totals and the full strip from the same view"() {
        given:
        def strengths = [strength("a1", 20.4d), strength("a2", 20.4d), strength("b1", 15d), strength("z1", 12d)]
        def viewer = new ProposalViewer(id("me"), false, Set.of(id("a1"), id("a2"), id("b1"), id("z1")))

        when:
        def admin = view(true, viewer, strengths)

        then:
        admin.strengths()*.power().sort() == [12, 15, 20, 20]
        admin.totalPowerA() == 40 && admin.totalPowerB() == 15 && admin.totalPowerBench() == 12
        admin.balanceScore() == 9L && admin.penaltyScore() == 9L
        admin.powerImbalance() == new BigDecimal("1.5") && admin.pairingPenalty() == 3L
        admin.positionImbalance() == 2 && admin.sideRotation() == 7L
        admin.aWins() == 0.5d && admin.draw() == 0.2d && admin.bWins() == 0.3d
    }

    def "flag OFF hides totals and strip from members and admins; the platform-admin bypass covers both"() {
        given:
        def strengths = [strength("a1", 20.4d), strength("a2", 20.4d), strength("b1", 15d), strength("z1", 12d)]

        expect: "flag OFF, plain member: structure only"
        def member = view(false, new ProposalViewer(id("me"), false, Set.of()), strengths)
        member.totalPowerA() == null && member.totalPowerB() == null && member.totalPowerBench() == null &&
                member.balanceScore() == null && member.powerImbalance() == null && member.aWins() == null &&
                member.strengths()*.power() == [null, null, null, null]

        and: "a partially-scoped admin under the flag OFF still gets NO totals and NO strip"
        def scoped = view(false, new ProposalViewer(id("me"), false, Set.of(id("a1"))), strengths)
        scoped.totalPowerA() == null && scoped.totalPowerB() == null && scoped.totalPowerBench() == null &&
                scoped.balanceScore() == null && scoped.powerImbalance() == null && scoped.aWins() == null &&
                scoped.strengths()*.power() == [20, null, null, null]

        and: "the platform admin bypass reaches the totals AND the strip with the flag OFF"
        def platform = view(false, new ProposalViewer(id("me"), true, Set.of()), strengths)
        platform.totalPowerA() == 40 && platform.totalPowerB() == 15 && platform.totalPowerBench() == 12
        platform.balanceScore() == 9L && platform.powerImbalance() == new BigDecimal("1.5") &&
                platform.aWins() == 0.5d
        platform.strengths()*.power().sort() == [12, 15, 20, 20]
    }

    def "an empty bench carries NO bench total, and generatedAt falls back to state.createdAt"() {
        given:
        def strengths = [strength("a1", 20d), strength("a2", 21d), strength("b1", 15d)]
        def lineup = new ProposalLineupDataValue([id("a1"), id("a2")], [id("b1")], [])
        def score = new ProposalScoreDataValue(BigDecimal.ONE, 0L, 0, 0L, 0L, BigDecimal.ONE)
        var evaluation = new ProposalEvaluationDataValue(score, new RatingForecastInfo(0.6d, 0.1d, 0.3d))
        var state = new ProposalStateDataValue(id("state"), id("team"), id("match"), 0, 0L,
                null, CREATED, null, null, null, null, null, lineup, evaluation)
        var generation = new ProposalGenerationDataValue(0, 42L, "F-P16-v1", null,
                CAPTURED.plusSeconds(3600), 4, null, null,
                new ProposalHistoryDataValue([], []), lineup, evaluation)

        when:
        def view = new ProposalViewsService(null, null, true)
                .view(new ProposalViewer(id("me"), false, Set.of()), state, generation, strengths)

        then:
        view.totalPowerBench() == null
        view.totalPowerA() == 41 && view.totalPowerB() == 15
        view.generatedAt() == CREATED
    }
}
