package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.CandidateScoreDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingForecastInfo;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;

final class CandidateBalancer {

    static final String VERSION = "probability-bands-v1";
    private static final int UNBALANCED = 4;
    private static final Comparator<CandidateScoreDataValue> ORDER = Comparator.comparingInt(CandidateScoreDataValue::band)
            .thenComparing(score -> score.band() == UNBALANCED ? score.gap() : BigDecimal.ZERO)
            .thenComparingInt(CandidateScoreDataValue::keepers)
            .thenComparingInt(CandidateScoreDataValue::otherPositions)
            .thenComparing(CandidateScoreDataValue::variance)
            .thenComparingLong(CandidateScoreDataValue::pairing)
            .thenComparingLong(CandidateScoreDataValue::rotation)
            .thenComparing(CandidateScoreDataValue::gap);

    private CandidateBalancer() {}

    static SplitSelection<CandidateScoreDataValue> choose(
            List<ProposalStrengthDataValue> roster, ProposalHistoryDataValue history, long seed,
            BiFunction<List<RatingEstimateInfo>, List<RatingEstimateInfo>, RatingForecastInfo> model) {
        var players = OrientedSplits.canonical(roster);
        var context = new ReferenceObjective(players, history);
        var priors = players.stream().map(ProposalStrengthDataValue::rating).toList();
        var variances = priors.stream().map(prior -> BigDecimal.valueOf(prior.variance())).toList();
        return new OrientedSplits(players, seed).choose((a, b) -> {
            var forecast = orientedForecast(model, priors, a, b);
            var gap = forecast.symmetricGap();
            var components = context.components(a, b);
            var variance = variance(variances, a).subtract(variance(variances, b)).abs();
            return new CandidateScoreDataValue(RatingForecastInfo.balanceBand(gap), gap, components.keepers(), components.otherPositions(),
                    variance, components.pairing(), components.rotation(), forecast);
        }, ORDER);
    }

    private static RatingForecastInfo orientedForecast(
            BiFunction<List<RatingEstimateInfo>, List<RatingEstimateInfo>, RatingForecastInfo> model,
            List<RatingEstimateInfo> priors, int a, int b) {
        // Evaluate both orientations in one numeric order so normal-model roundoff cannot break a symmetric gap tie.
        boolean reverse = a > b;
        var forecast = model.apply(OrientedSplits.members(reverse ? b : a, priors::get),
                OrientedSplits.members(reverse ? a : b, priors::get));
        return reverse ? new RatingForecastInfo(forecast.bWins(), forecast.draw(), forecast.aWins()) : forecast;
    }

    private static BigDecimal variance(List<BigDecimal> variances, int side) {
        var sum = BigDecimal.ZERO;
        while (side != 0) {
            sum = sum.add(variances.get(Integer.numberOfTrailingZeros(side)));
            side &= side - 1;
        }
        return sum;
    }
}
