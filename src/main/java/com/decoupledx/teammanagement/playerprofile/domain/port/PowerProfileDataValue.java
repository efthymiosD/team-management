package com.decoupledx.teammanagement.playerprofile.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.util.List;
import java.util.UUID;

public record PowerProfileDataValue(UUID profileId, Integer power, List<PreferredPosition> preferredPositions) {

    public PowerProfileDataValue {
        preferredPositions = List.copyOf(preferredPositions);
    }
}
