package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardService;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RankingApiImpl implements RankingApi {

    private final StatsDerivationService recalc;
    private final PlayerPerformanceService performance;
    private final LeaderboardService leaderboard;

    @Override
    public void refreshResultProjections(UUID teamId, UUID seasonId) {
        recalc.refreshResultProjections(teamId, seasonId);
    }

    @Override
    public PlayerPerformanceInfo playerPerformance(UUID teamId, UUID profileId) {
        return performance.forMember(teamId, profileId);
    }

    @Override
    public LeaderboardInfo leaderboard(UUID teamId, UUID seasonId) {
        return leaderboard.leaderboard(teamId, seasonId);
    }
}
