package com.decoupledx.teammanagement.playerprofile.adapter.persistence;

import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class CareerStatsPersistenceAdapter implements CareerStatsRepository {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    @Override
    public List<CareerStatsDataValue> findAll(UUID teamId, Collection<UUID> profileIds) {
        return named.query("""
                SELECT profile_id, full_name, games, wins, draws, losses, points
                FROM career_stats WHERE team_id = :teamId AND profile_id IN (:profileIds)
                """, Map.of("teamId", teamId, "profileIds", profileIds),
                (rs, _) -> new CareerStatsDataValue(rs.getObject("profile_id", UUID.class),
                        rs.getString("full_name"), rs.getInt("games"), rs.getInt("wins"),
                        rs.getInt("draws"), rs.getInt("losses"), rs.getInt("points")));
    }

    @Override
    public void replace(UUID teamId, List<CareerStatsDataValue> rows) {
        jdbc.update("DELETE FROM career_stats WHERE team_id = ?", teamId);
        if (!rows.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO career_stats (team_id, profile_id, full_name, games, wins, draws, losses, points)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, rows, 500, (ps, row) -> {
                        ps.setObject(1, teamId);
                        ps.setObject(2, row.profileId());
                        ps.setString(3, row.fullName());
                        ps.setInt(4, row.games());
                        ps.setInt(5, row.wins());
                        ps.setInt(6, row.draws());
                        ps.setInt(7, row.losses());
                        ps.setInt(8, row.points());
                    });
        }
    }
}
