package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/// Internal coordination boundary; not a human-facing rating or authorization surface.
public interface RankingRatingsApi {

    /// With an existing write transaction, refresh joins it so a batch can publish atomically.
    RatingPublicationInfo refresh();

    /// Fails with a retryable conflict when stale. Within a caller's write transaction,
    /// source guards remain held through its dependent write.
    CurrentRatingsInfo currentRatings(Collection<UUID> profileIds);

    /// Same guarded read; stale evidence is a normal skip for event consumers.
    Optional<CurrentRatingsInfo> freshRatings(Collection<UUID> profileIds);
}
