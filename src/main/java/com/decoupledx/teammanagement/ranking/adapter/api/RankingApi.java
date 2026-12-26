package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.UUID;

public interface RankingApi {

    /// Rebuilds the season standings and team career totals from persisted Match results.
    void refreshResultProjections(UUID teamId, UUID seasonId);

    /// The player's current season and career in the viewer's team.
    PlayerPerformanceInfo playerPerformance(UUID teamId, UUID profileId);

    /// Teammates-only standings. A null season id selects the open season.
    LeaderboardInfo leaderboard(UUID teamId, UUID seasonId);
}
