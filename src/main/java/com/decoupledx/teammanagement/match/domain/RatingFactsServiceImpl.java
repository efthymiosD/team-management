package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.domain.port.RatingFactDataValue;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsService;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RatingFactsServiceImpl implements RatingFactsService {

    private static final int MAX_BATCH = 256;

    private final RatingFactsRepository facts;

    @Override
    public long lockRevision() {
        return facts.lockRevision();
    }

    @Override
    public List<RatingFactDataValue> pageAfter(Instant playedAt, String sourceKey, int limit) {
        if (limit < 1 || limit > MAX_BATCH || (playedAt == null) != (sourceKey == null)) {
            throw new IllegalArgumentException("Invalid rating fact page");
        }
        return facts.pageAfter(playedAt, sourceKey, limit).stream().map(GuestSlots::balanceEligibleFact).toList();
    }

    @Override
    public long unresolvedPlayedTimes() {
        return facts.unresolvedPlayedTimes();
    }
}
