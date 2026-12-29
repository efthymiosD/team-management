package com.decoupledx.teammanagement.ranking

import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayReportDataValue
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayService
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue

import java.util.function.Supplier

final class ForecastReplayFixture {

    static ForecastReplayReportDataValue evaluate(TransactionRunner tx, MatchRatingFactsApi facts,
                                                  ForecastReplayService forecasts) {
        def ordinary = tx.run({
            facts.lockRevision()
            def rows = facts.pageAfter(null, null, 29)
            if (rows.size() != 28 || facts.unresolvedPlayedTimes() != 0 ||
                    rows.count { it.format() == "LEGACY_TOURNAMENT" } != 3 ||
                    rows.count { it.format() == "LEGACY_ORDINARY" } != 25) {
                throw new IllegalStateException("Unexpected historical forecast source counts")
            }
            rows.findAll { it.format() == "LEGACY_ORDINARY" }.collect {
                new RatingReplayGameDataValue(it.sourceKey(), it.playedAt(), it.eligible(), it.scoreA(),
                        it.scoreB(), it.sideA(), it.sideB(), it.guestsA(), it.guestsB())
            }
        } as Supplier)
        forecasts.compare(ordinary)
    }
}
