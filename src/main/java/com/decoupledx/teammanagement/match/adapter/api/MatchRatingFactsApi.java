package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;

/// Internal chronological feed. Hold the source guard in the caller's transaction across all pages.
public interface MatchRatingFactsApi {

    long lockRevision();

    List<RatingFactInfo> pageAfter(Instant playedAt, String sourceKey, int limit);

    long unresolvedPlayedTimes();
}
