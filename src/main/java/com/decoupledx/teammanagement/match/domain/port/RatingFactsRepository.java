package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;

public interface RatingFactsRepository {

    long lockRevision();

    void advanceRevision();

    List<RatingFactDataValue> pageAfter(Instant playedAt, String sourceKey, int limit);

    long unresolvedPlayedTimes();
}
