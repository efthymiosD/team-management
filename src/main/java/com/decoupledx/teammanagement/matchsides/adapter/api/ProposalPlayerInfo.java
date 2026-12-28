package com.decoupledx.teammanagement.matchsides.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProposalPlayerInfo(UUID profileId, String fullName, Instant votedAt,
        List<PreferredPosition> preferredPositions, Integer power) {

    public ProposalPlayerInfo {
        preferredPositions = List.copyOf(preferredPositions);
    }
}
