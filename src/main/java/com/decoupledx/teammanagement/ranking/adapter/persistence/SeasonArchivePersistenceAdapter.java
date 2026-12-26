package com.decoupledx.teammanagement.ranking.adapter.persistence;

import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardRowDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveRepository;
import java.sql.Types;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class SeasonArchivePersistenceAdapter implements SeasonArchiveRepository {

    private final JdbcTemplate jdbc;

    @Override
    public boolean exists(UUID teamId, UUID seasonId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM season_ranking_archives WHERE season_id = ? AND team_id = ?)
                """, Boolean.class, seasonId, teamId));
    }

    @Override
    public List<LeaderboardRowDataValue> rows(UUID teamId, UUID seasonId) {
        return jdbc.query("""
                SELECT r.* FROM season_ranking_rows r
                JOIN season_ranking_archives a USING (season_id)
                WHERE a.season_id = ? AND a.team_id = ?
                """, (rs, _) -> new LeaderboardRowDataValue(rs.getObject("profile_id", UUID.class),
                rs.getString("full_name"), rs.getObject("rank", Integer.class),
                rs.getInt("games"), rs.getInt("wins"), rs.getInt("draws"), rs.getInt("losses"),
                rs.getInt("points"), rs.getInt("win_rate_permille"), rs.getInt("career_points"),
                rs.getString("career_tier")), seasonId, teamId);
    }

    @Override
    public void insert(UUID teamId, UUID seasonId, List<LeaderboardRowDataValue> rows) {
        jdbc.update("INSERT INTO season_ranking_archives (season_id, team_id) VALUES (?, ?)", seasonId, teamId);
        if (!rows.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO season_ranking_rows (season_id, profile_id, full_name, rank, games, wins,
                        draws, losses, points, win_rate_permille, career_points, career_tier)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, rows, 500, (ps, row) -> {
                ps.setObject(1, seasonId);
                ps.setObject(2, row.profileId());
                ps.setString(3, row.fullName());
                ps.setObject(4, row.rank(), Types.INTEGER);
                ps.setInt(5, row.games());
                ps.setInt(6, row.wins());
                ps.setInt(7, row.draws());
                ps.setInt(8, row.losses());
                ps.setInt(9, row.points());
                ps.setInt(10, row.winRatePermille());
                ps.setInt(11, row.careerPoints());
                ps.setString(12, row.careerTier());
            });
        }
    }
}
