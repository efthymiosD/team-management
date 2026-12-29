package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayCohortDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayMetricDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayReportDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayService;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSideDataValue;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ForecastReplayServiceImpl implements ForecastReplayService {

    private final RatingCalculation engine;

    @Override
    public ForecastReplayReportDataValue compare(List<RatingReplayGameDataValue> ordinary) {
        var eligible = ordinary.stream().filter(game -> game.eligible() && game.playedAt() != null)
                .sorted(Comparator.comparing(RatingReplayGameDataValue::playedAt)
                        .thenComparing(RatingReplayGameDataValue::sourceKey)).toList();
        return new ForecastReplayReportDataValue(engine.replayModelVersion(), ordinary.size() - eligible.size(),
                replay(eligible), replay(eligible.stream().filter(game -> guestSlots(game) == 0).toList()));
    }

    private ForecastReplayCohortDataValue replay(List<RatingReplayGameDataValue> games) {
        return new ForecastReplayCohortDataValue(games.size(), games.stream().mapToLong(this::guestSlots).sum(),
                Arrays.stream(ForecastReplayModel.values()).map(model -> replayModel(model, games)).toList());
    }

    private ForecastReplayMetricDataValue replayModel(ForecastReplayModel model, List<RatingReplayGameDataValue> games) {
        var metrics = new ForecastReplayMetrics();
        Map<UUID, RatingEstimateDataValue> ratings = new HashMap<>();
        for (var game : games) {
            int outcome = Integer.compare(game.scoreA(), game.scoreB());
            if (model == ForecastReplayModel.NEUTRAL) {
                metrics.add(outcome, null);
            } else {
                var a = side(ratings, game.sideA(), game.guestsA());
                var b = side(ratings, game.sideB(), game.guestsB());
                metrics.add(outcome, engine.forecast(a, b));
                var update = model.update(engine, a, b, game);
                apply(ratings, game.sideA(), update.sideA());
                apply(ratings, game.sideB(), update.sideB());
            }
        }
        return metrics.summarize(model);
    }

    private RatingSideDataValue side(Map<UUID, RatingEstimateDataValue> ratings, List<UUID> named, long guests) {
        return new RatingSideDataValue(named.stream().map(id -> ratings.getOrDefault(id, engine.initialEstimate())).toList(), guests);
    }

    private static void apply(Map<UUID, RatingEstimateDataValue> ratings, List<UUID> named, List<RatingEstimateDataValue> updates) {
        for (int i = 0; i < named.size(); i++) {
            ratings.put(named.get(i), updates.get(i));
        }
    }

    private long guestSlots(RatingReplayGameDataValue game) {
        return game.guestsA() + game.guestsB();
    }
}
