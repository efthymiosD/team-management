package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RankingApiImpl implements RankingApi {

    private final StatsDerivationService recalc;

    @Override
    public void recomputeSeasonStandings(UUID teamId, UUID seasonId) {
        recalc.recomputeSeasonStandings(teamId, seasonId);
    }
}
