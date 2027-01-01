package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.UUID;

public interface RankingApi {

    /// Rebuilds the season standings and team career totals from persisted Match results.
    void refreshResultProjections(UUID teamId, UUID seasonId);

    /// The player's current season and career in the viewer's team.
    PlayerPerformanceInfo playerPerformance(UUID teamId, UUID profileId);

    /// Teammates-only standings. A null season id selects the open season.
    LeaderboardInfo leaderboard(UUID teamId, UUID seasonId);

    /// Admin-only import of HISTORICAL completed matches (FEAT-003, plan
    /// v2): dataset results stamped to the team's OPEN season in ONE
    /// all-or-nothing, per-team-serialized transaction; kick-off instant
    /// identity (D12) surfaces duplicates as the interactive 409 warning
    /// and the confirmed REPLACE/SKIP re-submit resolves them. The façade
    /// lives in ranking (dependency direction) because it orchestrates the
    /// derived stats/rating projections ranking owns; the row write itself
    /// stays in the match module via `HistoricalResultsApi`.
    MatchBatchImportInfo importHistoricalMatches(UUID teamId, MatchBatchImportRequest batch);
}
