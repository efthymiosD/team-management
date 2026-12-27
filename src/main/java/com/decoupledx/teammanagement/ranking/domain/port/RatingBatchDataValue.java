package com.decoupledx.teammanagement.ranking.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.util.List;

public record RatingBatchDataValue(RatingPublicationInfo publication, List<RatingProfileInfo> ratings) {
    public RatingBatchDataValue {
        ratings = List.copyOf(ratings);
    }
}
