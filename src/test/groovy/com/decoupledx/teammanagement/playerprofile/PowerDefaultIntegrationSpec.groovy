package com.decoupledx.teammanagement.playerprofile

import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.playerprofile.adapter.api.PowerProfileInfo
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource

@TestPropertySource(properties = "app.ranking.default-power-score=60")
class PowerDefaultIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired PlayerProfileApi players

    void cleanup() {
        truncate("player_profiles", "team_memberships")
    }

    def "The configured default of 60 does not create a rating or an appearance"() {
        given:
        UUID id = players.registerUnclaimedProfile("Unrated Player", "+48 600 000 000",
                null, null, []).profileId()
        def expected = [new PowerProfileInfo(id, 60, [])]

        expect:
        players.powerProfiles([id]) == expected
        players.powerProfiles([id]) == expected
        jdbc.queryForObject("SELECT count(*) FROM player_power WHERE profile_id = ?", Integer, id) == 0
        jdbc.queryForObject("SELECT count(*) FROM result_sides WHERE profile_id = ?", Integer, id) == 0
        jdbc.queryForObject("SELECT count(*) FROM career_stats WHERE profile_id = ?", Integer, id) == 0
    }
}
