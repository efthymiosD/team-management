package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProjectionDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayEntryDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSideDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingUpdateDataValue;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class RatingReplayPageService {

    private final RatingCalculation calculation;
    private final RatingReplayRepository replay;
    private final long revision;
    private final Map<RatingReplayTrack, Map<UUID, RatingReplayEntryDataValue>> tracks =
            new EnumMap<>(RatingReplayTrack.class);

    RatingReplayPageService(RatingCalculation calculation, RatingReplayRepository replay, long revision,
            Collection<UUID> canonicalIds) {
        this.calculation = calculation;
        this.replay = replay;
        this.revision = revision;
        for (RatingReplayTrack track : RatingReplayTrack.values()) {
            tracks.put(track, new HashMap<>());
        }
        replay.loadEntries(canonicalIds).forEach(entry ->
                tracks.get(RatingReplayTrack.valueOf(entry.track())).put(entry.profileId(), entry));
    }

    void apply(List<RatingReplayGameDataValue> games) {
        games.forEach(game -> {
            update(game, RatingReplayTrack.SERVED);
            update(game, RatingReplayTrack.CLASSIC_COMPARISON);
        });
        replay.saveEntries(tracks.values().stream().flatMap(entries -> entries.values().stream()).toList());
    }

    private void update(RatingReplayGameDataValue game, RatingReplayTrack track) {
        var entries = tracks.get(track);
        RatingSideDataValue sideA = priors(entries, game.sideA(), game.guestsA());
        RatingSideDataValue sideB = priors(entries, game.sideB(), game.guestsB());
        RatingUpdateDataValue update = switch (track) {
            case SERVED -> calculation.scoreMarginWeighted(sideA, sideB, game.scoreA(), game.scoreB());
            case CLASSIC_COMPARISON -> calculation.classic(sideA, sideB, game.scoreA(), game.scoreB());
        };
        applySide(entries, game.sideA(), update.sideA(), update, game.playedAt(), track);
        applySide(entries, game.sideB(), update.sideB(), update, game.playedAt(), track);
    }

    private RatingSideDataValue priors(Map<UUID, RatingReplayEntryDataValue> entries, List<UUID> side, long guests) {
        return new RatingSideDataValue(side.stream().map(id -> {
            RatingReplayEntryDataValue entry = entries.get(id);
            return entry == null ? calculation.initialEstimate() : entry.estimate();
        }).toList(), guests);
    }

    private void applySide(Map<UUID, RatingReplayEntryDataValue> entries, List<UUID> ids,
            List<RatingEstimateDataValue> posteriors, RatingUpdateDataValue update, Instant playedAt,
            RatingReplayTrack track) {
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            RatingReplayEntryDataValue prior = entries.get(id);
            long appearances = prior == null ? 1 : prior.projection().ratedAppearances() + 1;
            var projection = new RatingProjectionDataValue(appearances, playedAt, revision,
                    update.modelIdentifier(), update.parameterVersion());
            entries.put(id, new RatingReplayEntryDataValue(id, track.name(), posteriors.get(i), projection));
        }
    }
}
