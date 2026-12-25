package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.UUID;

public interface RankingApi {

    /// Recomputes the (team, season) standings from source — the team's
    /// recorded results read from match — rebuilding the season stats rows
    /// and allocating registration orders on first appearance.
    void recomputeSeasonStandings(UUID teamId, UUID seasonId);

    /// The player's current season and career in the viewer's team.
    PlayerPerformanceInfo playerPerformance(UUID teamId, UUID profileId);
}
