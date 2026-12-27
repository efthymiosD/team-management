package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;

public record RatingSideDataValue(List<RatingEstimateDataValue> named, int anonymousSlots) {

    public RatingSideDataValue {
        named = List.copyOf(named);
        if (anonymousSlots < 0 || (named.isEmpty() && anonymousSlots == 0)) {
            throw new IllegalArgumentException("Each side needs participants and a nonnegative anonymous count");
        }
    }

    public long size() {
        return (long) named.size() + anonymousSlots;
    }
}
