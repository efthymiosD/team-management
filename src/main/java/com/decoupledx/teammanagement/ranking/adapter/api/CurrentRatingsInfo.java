package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.util.List;

public record CurrentRatingsInfo(RatingPublicationInfo publication, List<RatingProfileInfo> ratings) {
    public CurrentRatingsInfo {
        ratings = List.copyOf(ratings);
    }
}
