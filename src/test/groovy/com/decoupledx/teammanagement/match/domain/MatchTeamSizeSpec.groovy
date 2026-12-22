package com.decoupledx.teammanagement.match.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.shared.ErrorCode
import spock.lang.Specification

/**
 * The predefined size option set and the display-only side-structure mapping
 * (owner rule 1 + D-P12): pure domain logic, no Spring and no database.
 */
class MatchTeamSizeSpec extends Specification {

    def "the required team size accepts exactly the predefined options"() {
        expect:
        MatchTeamSize.of(players) == size

        where:
        players || size
        10      || MatchTeamSize.TEN
        12      || MatchTeamSize.TWELVE
        15      || MatchTeamSize.FIFTEEN
        18      || MatchTeamSize.EIGHTEEN
    }

    def "an out-of-set required team size is MATCH_TEAM_SIZE_INVALID"() {
        when:
        MatchTeamSize.of(players)

        then:
        def e = thrown(BusinessException)
        e.errorCode() == ErrorCode.MATCH_TEAM_SIZE_INVALID

        where:
        players << [0, 9, 11, 13, 14, 16, 17, 19, 100, -1]
    }

    def "the side structure is derived display data: 5 v 5 / 6 v 6 / tournament placeholder"() {
        expect:
        size.sideStructure() == structure

        where:
        size                   || structure
        MatchTeamSize.TEN      || "5 v 5"
        MatchTeamSize.TWELVE   || "6 v 6"
        MatchTeamSize.FIFTEEN  || "Tournament format — coming later"
        MatchTeamSize.EIGHTEEN || "Tournament format — coming later"
    }
}
