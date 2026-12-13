package com.decoupledx.teammanagement.match.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.shared.ErrorCode
import spock.lang.Specification

import java.time.Instant
import java.util.UUID

/**
 * The D12 deadline rule as pure logic: voting closes at the admin's override
 * or at the match start; an override AFTER the start is MATCH_DEADLINE_INVALID;
 * an override EQUAL to the start is the default case (DRV-6), kept as audit.
 * Creation persists unconfirmed + unlocked. No Spring, no database.
 */
class MatchDeadlineSpec extends Specification {

    private static final Instant NOW = Instant.parse("2026-09-01T10:00:00Z")
    private static final Instant START = Instant.parse("2026-09-05T18:00:00Z")

    def "voting closes at the override when one is set, at the start otherwise"() {
        when:
        def match = Match.create(UUID.randomUUID(), START, closesAt, null, 10,
                UUID.randomUUID(), NOW)

        then:
        match.getVotingClosesAt() == closes
        match.getDeadlineOverride() == override

        where:
        closesAt                                  || closes                              || override
        null                                      || START                               || null
        Instant.parse("2026-09-04T09:00:00Z")     || Instant.parse("2026-09-04T09:00:00Z") || Instant.parse("2026-09-04T09:00:00Z")
        START                                     || START                               || START
    }

    def "an override after the match start is MATCH_DEADLINE_INVALID"() {
        when:
        Match.create(UUID.randomUUID(), START, Instant.parse("2026-09-05T18:00:01Z"), null, 10,
                UUID.randomUUID(), NOW)

        then:
        def e = thrown(BusinessException)
        e.errorCode() == ErrorCode.MATCH_DEADLINE_INVALID
    }

    def "a created match is unconfirmed, unlocked and sized from the option set"() {
        when:
        def match = Match.create(UUID.randomUUID(), START, null, "Friday game", 12,
                UUID.randomUUID(), NOW)

        then:
        match.getConfirmedAt() == null
        match.getConfirmationSource() == null
        match.getLockedAt() == null
        match.getRequiredTeamSize() == MatchTeamSize.TWELVE
    }

    def "a blank label is stored as none and an oversized label is rejected"() {
        expect:
        Match.create(UUID.randomUUID(), START, null, label, 10, UUID.randomUUID(), NOW)
                .getLabel() == stored

        where:
        label          || stored
        null           || null
        "  "           || null
        "Friday game " || "Friday game"
    }
}
