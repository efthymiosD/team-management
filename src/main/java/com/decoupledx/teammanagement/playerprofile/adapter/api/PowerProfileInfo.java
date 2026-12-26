package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.util.List;
import java.util.UUID;

public record PowerProfileInfo(UUID profileId, int power, List<PreferredPosition> preferredPositions) {

    public PowerProfileInfo {
        preferredPositions = List.copyOf(preferredPositions);
    }
}
