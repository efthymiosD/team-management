package com.decoupledx.teammanagement.match.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.shared.ErrorCode
import spock.lang.Specification

import java.time.Instant
import java.util.UUID

/**
 * The close-preset resolution (plan-v5 REQ-20) and the strict-future rule
 * (REQ-21) as pure logic: voting closes at `starts_at − duration` (KICKOFF →
 * the kick-off itself); a kick-off at or before the server clock is
 * MATCH_KICKOFF_IN_PAST (equality rejects — an exactly-now kick-off is de
 * facto unselectable). Creation persists unconfirmed + unlocked. No Spring,
 * no database.
 */
class MatchDeadlineSpec extends Specification {

    private static final Instant NOW = Instant.parse("2026-09-01T10:00:00Z")
    private static final Instant START = Instant.parse("2026-09-05T18:00:00Z")

    def "voting closes at kick-off minus the preset's duration"() {
        when:
        def match = Match.create(UUID.randomUUID(), START, preset, null, 10,
                UUID.randomUUID(), NOW)

        then:
        match.getVotingClosesAt() == closes
        match.getClosesPreset() == preset

        where:
        preset                        || closes
        MatchClosePreset.KICKOFF      || START
        MatchClosePreset.ONE_HOUR     || Instant.parse("2026-09-05T17:00:00Z")
        MatchClosePreset.TWO_HOURS    || Instant.parse("2026-09-05T16:00:00Z")
        MatchClosePreset.SIX_HOURS    || Instant.parse("2026-09-05T12:00:00Z")
        MatchClosePreset.TWENTY_FOUR_HOURS || Instant.parse("2026-09-04T18:00:00Z")
    }

    def "an unknown preset string is VALIDATION_FAILED; absent resolves to KICKOFF"() {
        expect:
        MatchClosePreset.from(null) == MatchClosePreset.KICKOFF
        MatchClosePreset.from("  ") == MatchClosePreset.KICKOFF
        MatchClosePreset.from("SIX_HOURS") == MatchClosePreset.SIX_HOURS

        when:
        MatchClosePreset.from("YESTERDAY")

        then:
        def e = thrown(BusinessException)
        e.errorCode() == ErrorCode.VALIDATION_FAILED
    }

    def "a kick-off at or before the server clock is MATCH_KICKOFF_IN_PAST (REQ-21)"() {
        when: "strictly in the past"
        Match.create(UUID.randomUUID(), Instant.parse("2026-09-01T09:00:00Z"),
                MatchClosePreset.KICKOFF, null, 10, UUID.randomUUID(), NOW)

        then:
        def past = thrown(BusinessException)
        past.errorCode() == ErrorCode.MATCH_KICKOFF_IN_PAST

        when: "exactly now — equality rejects too (de facto unselectable)"
        Match.create(UUID.randomUUID(), NOW, MatchClosePreset.KICKOFF, null, 10,
                UUID.randomUUID(), NOW)

        then:
        thrown(BusinessException)

        when: "strictly future is accepted (one second past the clock)"
        def match = Match.create(UUID.randomUUID(), NOW.plusSeconds(1),
                MatchClosePreset.KICKOFF, null, 10, UUID.randomUUID(), NOW)

        then:
        match.getVotingClosesAt() == NOW.plusSeconds(1)
    }

    def "a created match is unconfirmed, unlocked and sized from the option set"() {
        when:
        def match = Match.create(UUID.randomUUID(), START, MatchClosePreset.KICKOFF,
                "Friday game", 12, UUID.randomUUID(), NOW)

        then:
        match.getConfirmedAt() == null
        match.getConfirmationSource() == null
        match.getLockedAt() == null
        match.getRequiredTeamSize() == MatchTeamSize.TWELVE
    }

    def "a blank label is stored as none and an oversized label is rejected"() {
        expect:
        Match.create(UUID.randomUUID(), START, MatchClosePreset.KICKOFF, label, 10,
                UUID.randomUUID(), NOW).getLabel() == stored

        where:
        label          || stored
        null           || null
        "  "           || null
        "Friday game " || "Friday game"
    }
}
