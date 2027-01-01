package com.decoupledx.teammanagement.ranking.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchDataValue
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue
import com.decoupledx.teammanagement.shared.ErrorCode
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo
import spock.lang.Specification

/**
 * Pure name-resolution rules (FEAT-003, REQ-05 + plan v2 D12): exact names
 * against the CURRENT roster first (imported unclaimed members keep their
 * history), then the REPLACED rows' preserved side mappings (a confirmed
 * REPLACE re-resolves without re-creating historical profiles), then unknown
 * names become historical profiles in FIRST-APPEARANCE order; an ambiguous
 * roster (two members sharing one fullName) rejects the batch.
 */
class MatchNameResolutionSpec extends Specification {

    PlayerProfileApi players = Mock()
    MatchNameResolutionService resolution = new MatchNameResolutionService(players)

    def member(String name, String id) {
        new TeamMemberInfo(UUID.fromString(id), name, null, null, null, [], null, true, true, true, true)
    }

    def game(int row, List<String> sideA, List<String> sideB) {
        new MatchBatchGameDataValue(row, null, "2026-03-01T18:00:00+01:00", false, 1, 0, 0, 0, sideA, sideB)
    }

    def "members match first; unknown names are created in first-appearance order"() {
        given:
        def roster = [member("Nick F", "00000000-0000-0000-0000-00000000000a"),
                      member("Aris K", "00000000-0000-0000-0000-00000000000b")]
        def batch = new MatchBatchDataValue(null, null, [
                game(1, ["Nick F", "Old Timer"], ["Aris K"]),
                game(2, ["Zed Last"], ["Nick F"])])
        players.createHistoricalProfiles(["Old Timer", "Zed Last"]) >> [
                UUID.fromString("00000000-0000-0000-0000-000000000100"),
                UUID.fromString("00000000-0000-0000-0000-000000000200")]

        when:
        def resolved = resolution.resolve(roster, batch, [:])

        then: "members keep their live ids; the historical ids follow in appearance order"
        resolved.ids() == ["Nick F": UUID.fromString("00000000-0000-0000-0000-00000000000a"),
                           "Old Timer": UUID.fromString("00000000-0000-0000-0000-000000000100"),
                           "Aris K": UUID.fromString("00000000-0000-0000-0000-00000000000b"),
                           "Zed Last": UUID.fromString("00000000-0000-0000-0000-000000000200")]
        resolved.created() == 2
    }

    def "an ambiguous roster (two members sharing a name) rejects the batch"() {
        given:
        def roster = [member("Dup Name", "00000000-0000-0000-0000-00000000000a"),
                      member("Dup Name", "00000000-0000-0000-0000-00000000000b")]
        def batch = new MatchBatchDataValue(null, null, [game(1, ["Dup Name"], ["Nick F"])])

        when:
        resolution.resolve(roster, batch, [:])

        then:
        def failure = thrown(BusinessException)
        failure.errorCode() == ErrorCode.IMPORT_NAME_CONFLICT
    }
}
