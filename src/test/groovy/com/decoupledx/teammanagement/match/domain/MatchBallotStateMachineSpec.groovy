package com.decoupledx.teammanagement.match.domain

import com.decoupledx.common.error.BusinessException
import spock.lang.Specification

import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The match/ballot state machines (pure domain): the aggregate's transitions
 * per the revision-12 tables — confirmation (auto/manual), the ballot
 * open/soft-locked/closed moves, the immutable CANCELLED/COMPLETED states
 * (no reopen edge) and the result's COMPLETED stamp.
 */
class MatchBallotStateMachineSpec extends Specification {

    static final Instant NOW = Instant.parse("2026-09-01T10:00:00Z")
    static final Instant START = Instant.parse("2026-09-05T18:00:00Z")

    def "a created match is DRAFT with an OPEN ballot"() {
        when:
        def match = Match.create(UUID.randomUUID(), START, MatchClosePreset.KICKOFF, null, 90,
                UUID.randomUUID(), NOW)

        then:
        match.status == MatchStatus.DRAFT
        match.ballotState == BallotState.OPEN
        match.confirmedSize == null
        match.votingClosesAt == START
    }

    def "confirmation stamps the columns and closes the ballot — never on an immutable match"() {
        given:
        def match = created()

        when:
        match.confirmAuto(10, NOW)
        then:
        match.status == MatchStatus.CONFIRMED
        match.ballotState == BallotState.OPEN  // the caller closes it explicitly
        match.confirmationSource == MatchConfirmationSource.AUTO
        match.confirmedSize == 10

        when:
        match.closeBallot()
        then:
        match.ballotState == BallotState.CLOSED

        when:
        match.confirmManual(12, NOW)
        then:
        thrown(BusinessException)
    }

    def "a manual confirmation stamps MANUAL and closes early"() {
        given:
        def match = created()

        when:
        match.confirmManual(12, NOW)
        match.closeBallot()

        then:
        match.status == MatchStatus.CONFIRMED
        match.confirmationSource == MatchConfirmationSource.MANUAL
        match.ballotState == BallotState.CLOSED
    }

    def "cancel is terminal: CANCELLED + CLOSED ballot, immutable afterwards"() {
        given:
        def match = created()
        match.cancel(NOW)

        expect:
        match.status == MatchStatus.CANCELLED
        match.cancelledAt == NOW.truncatedTo(ChronoUnit.MICROS)
        match.ballotState == BallotState.CLOSED

        when:
        match.cancel(NOW)
        then:
        thrown(BusinessException)

        when:
        match.confirmAuto(10, NOW)
        then:
        thrown(BusinessException)
    }

    def "a recorded result completes the match — CONFIRMED matches only"() {
        given:
        def draft = created()

        when:
        draft.complete()
        then:
        thrown(BusinessException)

        when:
        def confirmed = created()
        confirmed.confirmAuto(10, NOW)
        confirmed.complete()
        then:
        confirmed.status == MatchStatus.COMPLETED

        when:
        confirmed.cancel(NOW)
        then:
        thrown(BusinessException)
    }

    def "the round trip through MatchDataValue preserves the state machine"() {
        given:
        def match = created()
        match.confirmManual(12, NOW)
        match.closeBallot()
        def restored = Match.from(match.toData())

        expect:
        with(restored) {
            status == MatchStatus.CONFIRMED
            ballotState == BallotState.CLOSED
            confirmedSize == 12
            confirmationSource == MatchConfirmationSource.MANUAL
        }
    }

    def "a vote reaching the smallest preset marks the ballot SOFT_LOCKED and an uneven withdrawal returns it to OPEN"() {
        given:
        def match = created()

        when:
        match.ballotToSoftLocked()
        then:
        match.ballotState == BallotState.SOFT_LOCKED

        when:
        match.ballotToOpen()
        then:
        match.ballotState == BallotState.OPEN
    }

    private static Match created() {
        Match.create(UUID.randomUUID(), START, MatchClosePreset.KICKOFF, "Sunday game", 90,
                UUID.randomUUID(), NOW)
    }
}
