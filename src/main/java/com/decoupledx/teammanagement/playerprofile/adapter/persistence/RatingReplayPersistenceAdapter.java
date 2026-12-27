package com.decoupledx.teammanagement.playerprofile.adapter.persistence;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProjectionDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingPublicationDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayEntryDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSourceDataValue;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class RatingReplayPersistenceAdapter implements RatingReplayRepository {

    private final JdbcTemplate jdbc;

    @Override
    public RatingPublicationDataValue lockPublication() {
        return jdbc.queryForObject("""
                SELECT revision, result_revision, identity_revision, model_version, eligibility_version
                FROM player_rating_publication WHERE singleton FOR UPDATE
                """, (rs, _) -> publication(rs));
    }

    @Override
    public void clearProjection() {
        // MVCC keeps the previous publication visible until this complete replay commits.
        jdbc.update("DELETE FROM player_ratings");
        jdbc.update("DELETE FROM player_rating_exclusions");
    }

    @Override
    public List<RatingReplayEntryDataValue> loadEntries(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT profile_id, projection, mean, variance, rated_appearances, last_played_at,
                       revision, model_identifier, parameter_version
                FROM player_ratings WHERE profile_id = ANY (?)
                """, ps -> ps.setObject(1, ids.toArray(UUID[]::new)), (rs, _) -> entry(rs));
    }

    @Override
    public void saveEntries(Collection<RatingReplayEntryDataValue> entries) {
        if (entries.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO player_ratings (profile_id, projection, mean, variance, rated_appearances,
                    last_played_at, revision, model_identifier, parameter_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (profile_id, projection) DO UPDATE SET
                    mean = excluded.mean, variance = excluded.variance, rated_appearances = excluded.rated_appearances,
                    last_played_at = excluded.last_played_at, revision = excluded.revision,
                    model_identifier = excluded.model_identifier, parameter_version = excluded.parameter_version
                """, entries, 256, (ps, entry) -> {
            RatingProjectionDataValue projection = entry.projection();
            ps.setObject(1, entry.profileId());
            ps.setString(2, entry.track());
            ps.setDouble(3, entry.estimate().mean());
            ps.setDouble(4, entry.estimate().variance());
            ps.setLong(5, projection.ratedAppearances());
            ps.setObject(6, projection.lastPlayedAt().atOffset(ZoneOffset.UTC));
            ps.setLong(7, projection.revision());
            ps.setString(8, projection.modelIdentifier());
            ps.setString(9, projection.parameterVersion());
        });
    }

    @Override
    public void saveExclusions(Map<String, String> exclusions) {
        if (exclusions.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("INSERT INTO player_rating_exclusions (source_key, reason) VALUES (?, ?)",
                new ArrayList<>(exclusions.entrySet()), exclusions.size(), (ps, exclusion) -> {
                    ps.setString(1, exclusion.getKey());
                    ps.setString(2, exclusion.getValue());
                });
    }

    @Override
    public void publish(RatingPublicationDataValue publication) {
        RatingSourceDataValue source = publication.source();
        jdbc.update("""
                UPDATE player_rating_publication
                SET revision = ?, result_revision = ?, identity_revision = ?, model_version = ?,
                    eligibility_version = ?, published_at = clock_timestamp()
                WHERE singleton
                """, publication.revision(), source.resultRevision(), source.identityRevision(),
                source.modelVersion(), source.eligibilityVersion());
    }

    private static RatingPublicationDataValue publication(ResultSet rs) throws SQLException {
        String version = rs.getString("model_version");
        var source = version == null ? null : new RatingSourceDataValue(rs.getLong("result_revision"),
                rs.getLong("identity_revision"), version, rs.getString("eligibility_version"));
        return new RatingPublicationDataValue(rs.getLong("revision"), source);
    }

    private static RatingReplayEntryDataValue entry(ResultSet rs) throws SQLException {
        var estimate = new RatingEstimateDataValue(rs.getDouble("mean"), rs.getDouble("variance"));
        var projection = new RatingProjectionDataValue(rs.getLong("rated_appearances"),
                rs.getObject("last_played_at", OffsetDateTime.class).toInstant(), rs.getLong("revision"),
                rs.getString("model_identifier"), rs.getString("parameter_version"));
        return new RatingReplayEntryDataValue(rs.getObject("profile_id", UUID.class),
                rs.getString("projection"), estimate, projection);
    }
}
