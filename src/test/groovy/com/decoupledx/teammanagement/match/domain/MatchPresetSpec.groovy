package com.decoupledx.teammanagement.match.domain

import spock.lang.Specification

/**
 * The configured ballot presets (framework-free): startup validation and the
 * met-preset resolution the confirm rules ride on.
 */
class MatchPresetSpec extends Specification {

    def "the default active presets resolve the smallest threshold and the largest met preset"() {
        given:
        def settings = new MatchBallotSettings([10, 12], [15, 18])

        expect:
        settings.smallestPreset() == 10
        settings.largestMet(9).empty
        settings.largestMet(10).get() == 10
        settings.largestMet(11).get() == 10
        settings.largestMet(12).get() == 12
        settings.largestMet(20).get() == 12
        settings.isActivePreset(10)
        settings.isActivePreset(12)
        !settings.isActivePreset(11)
        !settings.isActivePreset(15)
        !settings.isActivePreset(18)
    }

    def "preset configuration is validated at startup"() {
        when:
        new MatchBallotSettings(presets, reserved)

        then:
        thrown(IllegalArgumentException)

        where:
        presets      | reserved
        []           | []                       // empty active presets
        [10, 10]     | []                       // duplicates
        [12, 10]     | []                       // not ascending
        [10]         | [15, 15]                 // duplicates in the reserved set
        [10]         | [18, 15]                 // reserved not ascending
        [10]         | [1]                      // reserved below the floor
    }
}
