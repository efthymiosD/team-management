package com.decoupledx.teammanagement.ranking.domain

import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue
import java.time.OffsetDateTime
import spock.lang.Specification

/**
 * Pure invariants of the batch REFERENCE values (FEAT-003, plan v2):
 * identity is the team + normalized kick-off instant (D12) — the canonical
 * hash and the per-game fingerprint are REFERENCE values only (audit +
 * persisted provenance), never duplicate guards. The hash stays
 * deterministic, order-insensitive and formatting-insensitive; the
 * fingerprint changes with team, kick-off instant, scores and the side
 * partition.
 */
class MatchBatchIdentitySpec extends Specification {

    private static final UUID TEAM = UUID.fromString("00000000-0000-0000-0000-000000000001")

    def game(Map overrides = [:]) {
        new MatchBatchGameDataValue(1, overrides.label ?: "MD 1",
                overrides.kickOff ?: "2026-03-01T18:00:00+01:00",
                overrides.tournament ?: false,
                overrides.scoreA ?: 3, overrides.scoreB ?: 1,
                overrides.guestsA ?: 0, overrides.guestsB ?: 0,
                overrides.sideA ?: ["Nick F", "Aris K"], overrides.sideB ?: ["Rios P"])
    }

    def "the canonical hash is deterministic and independent of submission order"() {
        given:
        def batch = [game(), game(scoreA: 0, scoreB: 2, label: "MD 2")]

        expect:
        MatchBatchIdentity.canonicalHash(TEAM, batch) == MatchBatchIdentity.canonicalHash(TEAM, batch.reverse())
    }

    def "the canonical hash ignores labels and guest counts (formatting, not content)"() {
        expect:
        MatchBatchIdentity.canonicalHash(TEAM, [game(label: "Renamed", guestsA: 2)]) ==
                MatchBatchIdentity.canonicalHash(TEAM, [game()])
    }

    def "the canonical hash separates teams and reacts to real content changes"() {
        given:
        def otherTeam = UUID.fromString("00000000-0000-0000-0000-000000000002")

        expect: "identical content on another team is another batch"
        MatchBatchIdentity.canonicalHash(TEAM, [game()]) != MatchBatchIdentity.canonicalHash(otherTeam, [game()])
        and: "scores, kick-off and the side partition are content"
        MatchBatchIdentity.canonicalHash(TEAM, [game(scoreB: 2)]) != MatchBatchIdentity.canonicalHash(TEAM, [game()])
        MatchBatchIdentity.canonicalHash(TEAM, [game(kickOff: "2026-03-01T18:00:00+02:00")]) !=
                MatchBatchIdentity.canonicalHash(TEAM, [game()])
        MatchBatchIdentity.canonicalHash(TEAM, [game(sideA: ["Aris K", "Nick F"])]) ==
                MatchBatchIdentity.canonicalHash(TEAM, [game()])
        MatchBatchIdentity.canonicalHash(TEAM, [game(sideA: ["Rios P"], sideB: ["Nick F", "Aris K"])]) !=
                MatchBatchIdentity.canonicalHash(TEAM, [game()])
    }

    def "the game fingerprint is the team-scoped normalized row"() {
        given:
        def kickOff = OffsetDateTime.parse("2026-03-01T18:00:00+01:00")

        expect: "a reformatted copy of the same game collides (label + guest formatting aside)"
        MatchBatchIdentity.fingerprint(TEAM, kickOff, 3, 1, ["Aris K", "Nick F"], ["Rios P"]) ==
                MatchBatchIdentity.fingerprint(TEAM, kickOff, 3, 1, ["Nick F", "Aris K"], ["Rios P"])
        and: "a different team, instant, score or side split diverges"
        MatchBatchIdentity.fingerprint(TEAM, kickOff, 3, 1, ["Nick F"], ["Aris K"]) !=
                MatchBatchIdentity.fingerprint(TEAM, kickOff, 1, 3, ["Nick F"], ["Aris K"])
        MatchBatchIdentity.fingerprint(TEAM, kickOff, 3, 1, ["Nick F"], ["Aris K"]) !=
                MatchBatchIdentity.fingerprint(TEAM, kickOff.plusHours(1), 3, 1, ["Nick F"], ["Aris K"])
    }
}
