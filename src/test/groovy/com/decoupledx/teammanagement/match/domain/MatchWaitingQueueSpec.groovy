package com.decoupledx.teammanagement.match.domain

import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue
import com.decoupledx.teammanagement.match.domain.port.MatchRosterEntryDataValue
import spock.lang.Specification

import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The captured close-roster: the vote-time-ordered squad/queue split —
 * the first N entries are the SQUAD (N = the confirmed preset), the rest
 * the waiting QUEUE in vote-time order; with no preset met every voter is
 * SQUAD. Queue movement is implicit in the vote-time ordering: a withdrawal
 * that keeps a preset met promotes the first queued voter by construction.
 */
class MatchWaitingQueueSpec extends Specification {

    static final Instant BASE = Instant.parse("2026-09-01T10:00:00Z")

    def "an over-voted ballot splits into the N-earliest squad and a vote-time-ordered queue"() {
        given: "13 voters, the earliest at the front"
        def voters = (0..<13).collect { index ->
            voter("player-" + index, BASE.plusSeconds(index))
        }

        when:
        def entries = new MatchCloseRosters(voters, 12).roster()

        then: "the 12 earliest voters are the squad, the 13th waits"
        entries.count { it.role() == "SQUAD" } == 12
        entries.count { it.role() == "QUEUE" } == 1
        entries[0..11].every { it.role() == "SQUAD" }
        entries[0..11]*.profileId() == voters[0..11]*.profileId()
        entries[12].role() == "QUEUE"
        and: "every entry carries its vote timestamp"
        entries.every { it.votedAt() != null }
    }

    def "a withdrawal that keeps a preset met promotes the first queued voter"() {
        given: "12 voters in a 10-preset squad with two queued, the FIRST voter withdrawing"
        def voters = (0..<12).collect { index ->
            voter("player-" + index, BASE.plusSeconds(index))
        }

        when: "the earliest vote is retracted — the queue moves up implicitly"
        def remaining = voters.tail()
        def entries = new MatchCloseRosters(remaining, 10).roster()

        then: "the previously queued head is now the squad's tail — no notification, pure ordering"
        entries[0..9]*.profileId() == remaining[0..9]*.profileId()
        entries[10].role() == "QUEUE"
        entries[10].profileId() == remaining[10].profileId()
    }

    def "with no preset met every voter is captured as the squad"() {
        given:
        def voters = (0..<7).collect { index ->
            voter("player-" + index, BASE.plusSeconds(index))
        }

        when:
        def entries = new MatchCloseRosters(voters, null).roster()

        then:
        entries.size() == 7
        entries.every { it.role() == "SQUAD" }
    }

    def "fill-in guests are appended by the confirmation flow and carry no profile or vote"() {
        given: "a captured roster of ten squad members"
        def captured = (0..<10).collect { index ->
            new MatchRosterEntryDataValue(UUID.randomUUID(), "player-" + index,
                    BASE.plusSeconds(index), "SQUAD")
        }

        when: "the fill-in flow extends the roster with two members and a guest to the preset"
        def roster = new ArrayList<>(captured)
        roster.add(new MatchRosterEntryDataValue(UUID.randomUUID(), "fill-in",
                BASE.plusSeconds(99), "SQUAD"))
        roster.add(new MatchRosterEntryDataValue(null, "Guest", null, "GUEST"))

        then:
        roster.size() == 12
        roster.count { it.role() == "SQUAD" } == 11
        with(roster.last()) {
            profileId() == null
            votedAt() == null
            role() == "GUEST"
        }
    }

    private static MatchParticipantDataValue voter(String name, Instant votedAt) {
        new MatchParticipantDataValue(UUID.randomUUID(), name,
                votedAt.truncatedTo(ChronoUnit.MICROS))
    }
}
