package com.decoupledx.teammanagement.team.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition
import com.decoupledx.teammanagement.shared.ErrorCode
import com.decoupledx.teammanagement.team.domain.port.ImportedPlayerDataValue
import spock.lang.Specification

/**
 * Pure batch-input rules for the player import (FEAT-003, plan v2): the
 * configured roster bound and per-entry validation — name AND phone are
 * required (REQ-01), the phone canonical (REQ-15: country code required,
 * separators stripped, `00` → `+`), the failing row named. Names are
 * trimmed but are NOT identity (the name-conflict rejection is retired).
 */
class MemberImportRulesSpec extends Specification {

    def entry(int row, String fullName, String phone = "+306945550001") {
        new ImportedPlayerDataValue(row, fullName, phone, null, null, [])
    }

    def "the roster bound rejects an oversized batch before any write"() {
        when:
        MemberImportRules.assertBatch((1..4).collect { entry(it, "Player $it") }, 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.IMPORT_BATCH_TOO_LARGE
    }

    def "an empty batch is a validation failure"() {
        when:
        MemberImportRules.assertBatch([], 3)

        then:
        thrown(BusinessException)
    }

    def "a blank name fails validation naming the row"() {
        when:
        MemberImportRules.assertBatch([entry(1, "Nick F"), entry(2, "   ")], 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.VALIDATION_FAILED
        failure.message.contains("Row 2")
    }

    def "phone is REQUIRED — a missing or blank value names the row (BV-005)"() {
        when:
        MemberImportRules.assertBatch([entry(1, "Nick F"), entry(2, "Aris K", phone)], 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.VALIDATION_FAILED
        failure.message.contains("Row 2")
        failure.message.contains("phone")

        where:
        phone  | _
        null   | _
        "   "  | _
    }

    def "a phone without a country code fails validation naming the row (BV-029)"() {
        when:
        MemberImportRules.assertBatch([entry(2, "Nick F", "694555")], 3)

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.VALIDATION_FAILED
        failure.message.contains("Row 2")
        failure.message.contains("country code")
    }

    def "phones normalize on write: separators stripped, 00 → + (REQ-15)"() {
        expect:
        MemberImportRules.assertBatch([entry(1, "Nick F", raw)], 3)[0].phone() == canonical

        where:
        raw                    | canonical
        "+306945550001"        | "+306945550001"
        "+48600000002"      | "+48600000002"
        "0048 600-000-003"     | "+48600000003"
        "+48 (600) 000 004"    | "+48600000004"
    }

    def "names are normalized (trimmed) — name is not identity"() {
        expect:
        MemberImportRules.assertBatch([entry(1, "  Nick F  ")], 3)[0].fullName() == "Nick F"
    }

    def "preferred positions ride the entry unchanged"() {
        given:
        def withRoles = new ImportedPlayerDataValue(1, "Aris K", "+306945550005", null, null,
                [PreferredPosition.GK, PreferredPosition.DEFENDER])

        expect:
        MemberImportRules.assertBatch([withRoles], 3)[0].preferredPositions() ==
                [PreferredPosition.GK, PreferredPosition.DEFENDER]
    }
}
