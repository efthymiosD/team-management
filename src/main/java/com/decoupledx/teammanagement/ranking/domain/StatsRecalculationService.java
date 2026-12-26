package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class StatsRecalculationService implements StatsDerivationService {

    private final MatchApi matches;
    private final StatsRepository stats;
    private final PlayerProfileApi players;
    private final RegistrationOrderService registration;
    private final TransactionRunner tx;

    @Override
    public void refreshResultProjections(UUID teamId, UUID seasonId) {
        tx.run(() -> {
            stats.lockTeamProjection(teamId);
            var totals = new ResultStatistics(seasonId, matches.resultsForTeam(teamId));
            var orders = registration.allocateMissing(teamId, totals.profilesInResultOrder());
            stats.replaceSeasonRows(teamId, seasonId, totals.seasonRows(teamId, seasonId, orders));
            players.replaceTeamCareer(teamId, totals.careerRows());
        });
    }
}
