package com.decoupledx.teammanagement.playerprofile

import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingProjectionInfo
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException

class RatingProjectionIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()


    private static final OffsetDateTime PLAYED = OffsetDateTime.parse("2026-08-31T18:30:20.123456Z")
    private static final String PARAMETER_VERSION = "test-parameters-v1"

    @Autowired PlayerProfileApi players

    void cleanup() {
        truncate("player_profiles", "team_memberships")
    }

    def "BV-057: new profile resolves 50 and the default prior without storing a rating or appearance"() {
        given:
        UUID id = register("New synthetic player")
        def ids = [id, UUID.randomUUID()]

        when:
        def display = players.powerProfiles(ids)
        def (rating) = players.ratingProfiles(ids)

        then:
        display*.profileId() == [id]
        display*.power() == [50]
        rating.profileId() == id
        rating.mean() == 25d
        rating.sigma() == 25d / 3
        rating.ratedAppearances() == 0
        rating.projection() == null
        jdbc.queryForObject("SELECT count(*) FROM player_ratings WHERE profile_id = ?", Integer, id) == 0
        jdbc.queryForObject("SELECT count(*) FROM result_sides WHERE profile_id = ?", Integer, id) == 0
        jdbc.queryForObject("SELECT count(*) FROM career_stats WHERE profile_id = ?", Integer, id) == 0
        players.ratingProfiles([]).isEmpty()
    }

    def "a batch returns stored estimates and ordered positions without mixing classic and served projections"() {
        given:
        UUID both = register("Both projections", [PreferredPosition.MIDFIELDER, PreferredPosition.GK])
        UUID comparisonOnly = register("Classic only")
        UUID upper = register("Upper bound")
        UUID lower = register("Lower bound")
        double mean = 26.556611994852577d
        double variance = 66.59747410815088d
        insert(both, "SERVED", mean, variance, "trueskill-goal-margin-v1", 7L)
        insert(both, "CLASSIC_COMPARISON", 26.965875696635408d, 65.84712416121485d)
        insert(comparisonOnly, "CLASSIC_COMPARISON", 32d, 55d)
        insert(upper, "SERVED", 100d, 50d)
        insert(lower, "SERVED", -100d, 50d)
        def ids = [both, comparisonOnly, upper, lower, UUID.randomUUID()]

        when:
        def raw = players.ratingProfiles(ids).collectEntries { [(it.profileId()): it] }
        def display = players.powerProfiles(ids).collectEntries { [(it.profileId()): it.power()] }

        then:
        raw.keySet() == [both, comparisonOnly, upper, lower].toSet()
        Double.doubleToRawLongBits(raw[both].mean()) == Double.doubleToRawLongBits(mean)
        Double.doubleToRawLongBits(raw[both].variance()) == Double.doubleToRawLongBits(variance)
        raw[both].preferredPositions() == [PreferredPosition.MIDFIELDER, PreferredPosition.GK]
        raw[both].projection() == new RatingProjectionInfo(3, Instant.from(PLAYED), 7,
                "trueskill-goal-margin-v1", PARAMETER_VERSION)
        raw[comparisonOnly].mean() == 25d
        raw[comparisonOnly].projection() == null
        display == [(both): 53, (comparisonOnly): 50, (upper): 100, (lower): 0]
        players.ratingProfiles([both]) == [raw[both]]
        jdbc.queryForObject("SELECT count(*) FROM player_ratings", Integer) == 5
    }

    def "the baseline rejects non-finite ratings and nonpositive variance"() {
        given:
        UUID id = register("Invalid projection")

        when:
        insert(id, "SERVED", mean, variance)

        then:
        thrown(DataIntegrityViolationException)
        players.ratingProfiles([id]).first().projection() == null
        jdbc.queryForObject("SELECT count(*) FROM player_ratings WHERE profile_id = ?", Integer, id) == 0

        where:
        mean                     | variance
        Double.NaN               | 1d
        Double.POSITIVE_INFINITY | 1d
        Double.NEGATIVE_INFINITY | 1d
        25d                      | Double.NaN
        25d                      | Double.POSITIVE_INFINITY
        25d                      | 0d
        25d                      | -1d
    }

    private UUID register(String name, List<PreferredPosition> positions = []) {
        players.registerUnclaimedProfile(name, "+486000000" + phoneSeq.incrementAndGet(), null, null, positions).profileId()
    }

    private void insert(UUID id, String projection, double mean, double variance,
                        String model = "trueskill-classic-v1", long revision = 1L) {
        jdbc.update("""
                INSERT INTO player_ratings (profile_id, projection, mean, variance, rated_appearances, last_played_at,
                                            revision, model_identifier, parameter_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, projection, mean, variance, 3L, PLAYED, revision, model, PARAMETER_VERSION)
    }
}
