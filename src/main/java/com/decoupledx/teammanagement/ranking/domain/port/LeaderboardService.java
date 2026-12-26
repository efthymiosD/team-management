package com.decoupledx.teammanagement.ranking.domain.port;

import com.decoupledx.teammanagement.ranking.adapter.api.LeaderboardInfo;
import java.util.UUID;

public interface LeaderboardService {

    /// A teammates-only read; a null season id selects the open season without creating one.
    LeaderboardInfo leaderboard(UUID teamId, UUID seasonId);
}
