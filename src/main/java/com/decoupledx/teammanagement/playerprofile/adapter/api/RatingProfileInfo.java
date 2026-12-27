package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.util.List;
import java.util.UUID;

public record RatingProfileInfo(UUID profileId, double mean, double variance, List<PreferredPosition> preferredPositions,
        RatingProjectionInfo projection) {

    public RatingProfileInfo {
        preferredPositions = List.copyOf(preferredPositions);
    }

    public double sigma() {
        return Math.sqrt(variance);
    }

    public long ratedAppearances() {
        return projection == null ? 0 : projection.ratedAppearances();
    }
}
