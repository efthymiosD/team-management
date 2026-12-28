package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProposalPlayerViewDataValue(UUID profileId, String fullName, Instant votedAt,
        List<PreferredPosition> preferredPositions, Integer power) {

    public ProposalPlayerViewDataValue {
        preferredPositions = List.copyOf(preferredPositions);
    }
}
