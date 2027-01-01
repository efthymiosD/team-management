package com.decoupledx.teammanagement.shared

import spock.lang.Specification

/**
 * The canonical phone core (FEAT-003 REQ-15, decision D7): stored values
 * are ALWAYS +<country code><digits> with NO separators; a leading 00
 * normalizes to +; spaces/dashes/parentheses are stripped on write; a value
 * WITHOUT a country code is rejected. Any valid +<country code> is accepted
 * (D10). The ONE rule every phone-writing surface shares.
 */
class PhoneNumbersSpec extends Specification {

    def "canonical values pass through unchanged"() {
        expect:
        PhoneNumbers.normalize("+306945550001") == "+306945550001"
        PhoneNumbers.normalize("+486945550142") == "+486945550142"
    }

    def "separators are stripped on write (REQ-15)"() {
        expect:
        PhoneNumbers.normalize("+48600000001") == "+48600000001"
        PhoneNumbers.normalize("+48600000002") == "+48600000002"
        PhoneNumbers.normalize("+48 (600) 000 003") == "+48600000003"
    }

    def "a leading 00 country-code prefix normalizes to +"() {
        expect:
        PhoneNumbers.normalize("0048600000004") == "+48600000004"
        PhoneNumbers.normalize("0048 600 000 005") == "+48600000005"
    }

    def "blank input is null (the optional-phone regimes decide presence)"() {
        expect:
        PhoneNumbers.normalize(null) == null
        PhoneNumbers.normalize("   ") == null
    }

    def "a value without a country code is rejected"() {
        when:
        PhoneNumbers.normalize(input)

        then:
        thrown(IllegalArgumentException)

        where:
        input           | _
        "694555"        | _
        "0694555001"    | _
    }

    def "malformed shapes are rejected (wrong characters, too short, double +)"() {
        when:
        PhoneNumbers.normalize(input)

        then:
        thrown(IllegalArgumentException)

        where:
        input               | _
        "+30 694 A55 0001"  | _
        "+30 694 5"         | _
        "++306945550001"    | _
        "0030+6945550001"   | _
    }
}
