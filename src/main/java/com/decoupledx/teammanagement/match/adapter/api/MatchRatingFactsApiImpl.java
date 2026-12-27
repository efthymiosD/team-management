package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.domain.port.RatingFactsService;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MatchRatingFactsApiImpl implements MatchRatingFactsApi {

    private final RatingFactsService facts;

    @Override
    public long lockRevision() {
        return facts.lockRevision();
    }

    @Override
    public List<RatingFactInfo> pageAfter(Instant playedAt, String sourceKey, int limit) {
        return facts.pageAfter(playedAt, sourceKey, limit).stream()
                .map(f -> new RatingFactInfo(f.sourceKey(), f.playedAt(), f.format(), f.eligible(),
                        f.scoreA(), f.scoreB(), f.sideA(), f.sideB(), f.guestsA(), f.guestsB()))
                .toList();
    }

    @Override
    public long unresolvedPlayedTimes() {
        return facts.unresolvedPlayedTimes();
    }
}
