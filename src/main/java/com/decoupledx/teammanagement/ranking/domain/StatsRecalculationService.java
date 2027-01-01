package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import java.util.List;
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
            rebuild(teamId, seasonId);
        });
    }

    @Override
    public void seedHistoricalProjections(UUID teamId, UUID seasonId, List<HistoricalRegistrationDataValue> roster) {
        tx.run(() -> {
            stats.lockTeamProjection(teamId);
            stats.seedHistoricalRegistrations(teamId, roster);
            rebuild(teamId, seasonId);
        });
    }

    private void rebuild(UUID teamId, UUID seasonId) {
        var totals = new ResultStatistics(seasonId, matches.resultsForTeam(teamId), stats.historicalRegistrations(teamId));
        var orders = registration.allocateMissing(teamId, totals.profilesInResultOrder());
        stats.replaceSeasonRows(teamId, seasonId, totals.seasonRows(teamId, seasonId, orders));
        players.replaceTeamCareer(teamId, totals.careerRows());
    }
}
