package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProposalStrengthDataValue(UUID profileId, UUID ratedProfileId, String fullName, Instant votedAt, double power,
        RatingEstimateInfo rating, boolean initial, List<PreferredPosition> preferredPositions) {

    public ProposalStrengthDataValue {
        preferredPositions = List.copyOf(preferredPositions);
    }
}
