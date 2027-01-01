package com.decoupledx.teammanagement.ranking.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchDataValue
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue
import com.decoupledx.teammanagement.shared.ErrorCode
import spock.lang.Specification

/**
 * Pure batch-input rules for the match import (FEAT-003, plan v2): the
 * configured game bound, the WHOLE-batch tournament rejection naming the
 * rows (D2), per-row field validation naming the row/field, name trimming,
 * the confirmed duplicate action, and the intra-batch KICK-OFF identity
 * guard (D12 — identity is the team + normalized kick-off instant).
 */
class MatchImportRulesSpec extends Specification {

    def game(Map overrides = [:]) {
        new MatchBatchGameDataValue(
                overrides.containsKey('row') ? overrides.row : 1,
                overrides.containsKey('label') ? overrides.label : "MD 1",
                overrides.containsKey('kickOff') ? overrides.kickOff : "2026-03-01T18:00:00+01:00",
                overrides.containsKey('tournament') ? overrides.tournament : false,
                overrides.containsKey('scoreA') ? overrides.scoreA : 3,
                overrides.containsKey('scoreB') ? overrides.scoreB : 1,
                overrides.containsKey('guestsA') ? overrides.guestsA : 0,
                overrides.containsKey('guestsB') ? overrides.guestsB : 0,
                overrides.containsKey('sideA') ? overrides.sideA : ["Nick F"],
                overrides.containsKey('sideB') ? overrides.sideB : ["Aris K"])
    }

    /// The failing row in the validation where-block: an explicit record
    /// builder through putAll (map merges and elvis operators drop null
    /// values and empty lists).
    def secondRow(Map overrides = [:]) {
        def base = [row: 2, label: "MD 1", kickOff: "2026-03-01T18:00:00+01:00", scoreA: 3, scoreB: 1,
                    guestsA: 0, guestsB: 0, sideA: ["Nick F"], sideB: ["Aris K"]]
        base.putAll(overrides)
        new MatchBatchGameDataValue(base.row, base.label, base.kickOff, false, base.scoreA, base.scoreB,
                base.guestsA, base.guestsB, base.sideA, base.sideB)
    }

    def batch(List<MatchBatchGameDataValue> games, String kickOffAction = null) {
        new MatchBatchDataValue(null, kickOffAction, games)
    }

    def "the game bound rejects an oversized batch"() {
        when:
        MatchImportRules.validated(batch((1..4).collect { game(row: it) }), 3)

        then:
        thrown(BusinessException)
    }

    def "an empty batch is a validation failure"() {
        when:
        MatchImportRules.validated(batch([]), 3)

        then:
        thrown(BusinessException)
    }

    def "tournament rows reject the WHOLE batch naming every row"() {
        when:
        MatchImportRules.validated(batch([game(row: 1), game(row: 2, tournament: true),
                                          game(row: 3, tournament: true)]), 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.IMPORT_TOURNAMENT_UNSUPPORTED
        failure.message.contains("2") && failure.message.contains("3")
    }

    def "row fields are validated and the failing row is named"() {
        when: "the good row sits on a DIFFERENT kick-off than the failing one"
        MatchImportRules.validated(batch([
                game(row: 1, kickOff: "2026-03-01T10:00:00+01:00"), secondRow(overrides)]), 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.VALIDATION_FAILED
        failure.message.startsWith("Row 2: ")

        where:
        overrides                        | _
        [kickOff: "not-a-date"]          | _
        [kickOff: null]                  | _
        [scoreA: -1]                     | _
        [scoreB: -1]                     | _
        [guestsA: -2]                    | _
        [sideA: []]                      | _
        [sideA: ["   "]]                 | _
        [sideA: ["x" * 201]]             | _
        [label: "x" * 201]               | _
    }

    def "side names and labels are trimmed; a blank label becomes null"() {
        when:
        def rows = MatchImportRules.validated(batch([game(sideA: ["  Nick F  "], label: "  ")]), 3)

        then:
        rows[0].sideA() == ["Nick F"]
        rows[0].label() == null
    }

    def "identity is the kick-off instant: a repeated kick-off inside one batch is a duplicate (D12)"() {
        when:
        MatchImportRules.validated(batch([game(row: 1), secondRow(overrides)]), 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.IMPORT_GAME_DUPLICATE
        failure.message.contains("Row 2")

        where: "different labels, scores or sides do NOT rescue a shared kick-off"
        overrides                                                | _
        [label: "Renamed"]                                       | _
        [scoreA: 0, scoreB: 0]                                   | _
        [sideA: ["Someone Else"]]                                | _
        [kickOff: "2026-03-01T19:00:00+02:00"]                   | _ // same INSTANT, other offset
    }

    def "the confirmed duplicate action is validated (D12)"() {
        expect:
        MatchImportRules.assertKickOffAction(null) == null
        MatchImportRules.assertKickOffAction("  ") == null
        MatchImportRules.assertKickOffAction(" REPLACE ") == "REPLACE"
        MatchImportRules.assertKickOffAction("SKIP") == "SKIP"

        when:
        MatchImportRules.assertKickOffAction("MERGE")

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.VALIDATION_FAILED
    }

    def "the batchRef is trimmed, may be blank (no ref) and is length-bounded"() {
        expect:
        MatchImportRules.assertBatchRef(" march-2026 ") == "march-2026"
        MatchImportRules.assertBatchRef("   ") == null
        MatchImportRules.assertBatchRef(null) == null

        when:
        MatchImportRules.assertBatchRef("x" * 201)

        then:
        thrown(BusinessException)
    }
}
