package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProposalInputsDataValue(UUID matchId, UUID teamId, Instant cutoffAt, Instant capturedAt,
        Instant kickoffAt, int requiredTeamSize, long seed, String policyVersion, RatingPublicationInfo publication,
        ProposalHistoryDataValue history, List<ProposalStrengthDataValue> strengths, String origin) {

    public ProposalInputsDataValue {
        strengths = List.copyOf(strengths);
    }
}
