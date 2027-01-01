package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardService;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchImportOutcomeDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchImportService;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RankingApiImpl implements RankingApi {

    private final StatsDerivationService recalc;
    private final PlayerPerformanceService performance;
    private final LeaderboardService leaderboard;
    private final MatchBatchImportService imports;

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

    @Override
    public MatchBatchImportInfo importHistoricalMatches(UUID teamId, MatchBatchImportRequest batch) {
        MatchBatchImportOutcomeDataValue outcome = imports.importHistoricalMatches(teamId,
                toPort(teamId, batch));
        return new MatchBatchImportInfo(outcome.importedResults(), outcome.replacedResults(),
                outcome.historicalPlayers(), outcome.seasonId(), outcome.batchHash());
    }

    /// The rows are indexed 1..n in SUBMISSION order — the source row on
    /// match_results and the honest conflict/validation pointer.
    private static MatchBatchDataValue toPort(UUID teamId, MatchBatchImportRequest batch) {
        List<MatchBatchGameDataValue> games = new ArrayList<>();
        if (batch.games() != null) {
            for (int i = 0; i < batch.games().size(); i++) {
                var game = batch.games().get(i);
                games.add(new MatchBatchGameDataValue(i + 1, game.label(), game.kickOff(),
                        game.tournament(), game.scoreA(), game.scoreB(), game.guestsA(), game.guestsB(),
                        game.sideA(), game.sideB()));
            }
        }
        return new MatchBatchDataValue(batch.batchId(), batch.kickOffAction(), games);
    }
}
