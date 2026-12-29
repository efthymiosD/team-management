package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import com.decoupledx.teammanagement.ranking.domain.port.GlobalRatingService;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RankingRatingsApiImpl implements RankingRatingsApi {

    private final GlobalRatingService ratings;

    @Override
    public RatingPublicationInfo refresh() {
        return ratings.refresh();
    }

    @Override
    public CurrentRatingsInfo currentRatings(Collection<UUID> profileIds) {
        var batch = ratings.currentRatings(profileIds);
        return new CurrentRatingsInfo(batch.publication(), batch.ratings());
    }

    @Override
    public Optional<CurrentRatingsInfo> freshRatings(Collection<UUID> profileIds) {
        return ratings.freshRatings(profileIds).map(batch -> new CurrentRatingsInfo(batch.publication(), batch.ratings()));
    }
}
