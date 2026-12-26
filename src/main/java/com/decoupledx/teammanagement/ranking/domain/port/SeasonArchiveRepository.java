package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;
import java.util.UUID;

public interface SeasonArchiveRepository {

    boolean exists(UUID teamId, UUID seasonId);

    List<LeaderboardRowDataValue> rows(UUID teamId, UUID seasonId);

    /// Inserts the archive marker and all rows together within the projection transaction.
    void insert(UUID teamId, UUID seasonId, List<LeaderboardRowDataValue> rows);
}
