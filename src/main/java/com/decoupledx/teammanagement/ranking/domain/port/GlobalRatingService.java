package com.decoupledx.teammanagement.ranking.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface GlobalRatingService {

    RatingPublicationInfo refresh();

    void recoverOnStartup();

    RatingBatchDataValue currentRatings(Collection<UUID> profileIds);

    Optional<RatingBatchDataValue> freshRatings(Collection<UUID> profileIds);
}
