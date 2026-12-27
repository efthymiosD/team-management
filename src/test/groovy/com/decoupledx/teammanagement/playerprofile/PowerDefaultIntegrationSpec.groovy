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

    def "BV-057: the configured default of 60 does not change the initial distribution or create an appearance"() {
        given:
        UUID id = players.registerUnclaimedProfile("Unrated Player", "+48 600 000 000",
                null, null, []).profileId()
        def expected = [new PowerProfileInfo(id, 60, [])]

        expect:
        players.powerProfiles([id]) == expected
        players.powerProfiles([id]) == expected
        players.ratingProfiles([id]).with { ratings ->
            assert ratings.size() == 1
            assert ratings[0].mean() == 25d
            assert ratings[0].sigma() == 25d / 3
            assert ratings[0].projection() == null
            assert ratings[0].ratedAppearances() == 0
            true
        }
        jdbc.queryForObject("SELECT count(*) FROM player_ratings WHERE profile_id = ?", Integer, id) == 0
        jdbc.queryForObject("SELECT count(*) FROM result_sides WHERE profile_id = ?", Integer, id) == 0
        jdbc.queryForObject("SELECT count(*) FROM career_stats WHERE profile_id = ?", Integer, id) == 0
    }
}
