package com.decoupledx.teammanagement.playerprofile.adapter.persistence;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProjectionDataValue;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PlayerRatingPersistenceAdapter implements PlayerRatingRepository {

    private final NamedParameterJdbcTemplate named;

    @Override
    public List<RatingProfileDataValue> findServedProfiles(Collection<UUID> profileIds) {
        return named.query("""
                SELECT p.id, rating.mean, rating.variance, rating.rated_appearances, rating.last_played_at,
                       rating.revision, rating.model_identifier, rating.parameter_version,
                       array_agg(pos.position ORDER BY pos.sort_order)
                           FILTER (WHERE pos.position IS NOT NULL) AS positions
                FROM player_profiles p
                LEFT JOIN player_ratings rating ON rating.profile_id = p.id AND rating.projection = 'SERVED'
                LEFT JOIN player_preferred_positions pos ON pos.profile_id = p.id
                WHERE p.id IN (:profileIds)
                GROUP BY p.id, rating.profile_id, rating.projection
                """, Map.of("profileIds", profileIds), (rs, _) -> mapProfile(rs));
    }

    private static RatingProfileDataValue mapProfile(ResultSet rs) throws SQLException {
        String model = rs.getString("model_identifier");
        RatingEstimateDataValue estimate = model == null ? null
                : new RatingEstimateDataValue(rs.getDouble("mean"), rs.getDouble("variance"));
        RatingProjectionDataValue projection = model == null ? null : new RatingProjectionDataValue(
                rs.getLong("rated_appearances"), rs.getObject("last_played_at", OffsetDateTime.class).toInstant(),
                rs.getLong("revision"), model, rs.getString("parameter_version"));
        return new RatingProfileDataValue(rs.getObject("id", UUID.class), estimate, positions(rs), projection);
    }

    private static List<PreferredPosition> positions(ResultSet rs) throws SQLException {
        Array positions = rs.getArray("positions");
        if (positions == null) {
            return List.of();
        }
        try {
            return Arrays.stream((String[]) positions.getArray()).map(PreferredPosition::valueOf).toList();
        } finally {
            positions.free();
        }
    }
}
