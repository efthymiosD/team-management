package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RankingApiImpl implements RankingApi {

    private final StatsDerivationService recalc;
    private final PlayerPerformanceService performance;

    @Override
    public void recomputeSeasonStandings(UUID teamId, UUID seasonId) {
        recalc.recomputeSeasonStandings(teamId, seasonId);
    }

    @Override
    public PlayerPerformanceInfo playerPerformance(UUID teamId, UUID profileId) {
        return performance.forMember(teamId, profileId);
    }
}
