package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.UUID;

/**
 * The ranking module's API surface: the standings derivation entry point
 * (also the synchronous path the legacy import uses — no event lag inside
 * the import's assertions). The leaderboard/archived-season views land with
 * the leaderboard subtask.
 */
public interface RankingApi {

    /**
     * Recomputes the (team, season) standings from source — the team's
     * recorded results read from match — rebuilding the season stats rows
     * and allocating registration orders on first appearance.
     */
    void recomputeSeasonStandings(UUID teamId, UUID seasonId);
}
