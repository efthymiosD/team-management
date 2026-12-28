package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.time.Instant;
import java.util.UUID;

public record ProposalGenerationDataValue(int generation, long seed, String policyVersion,
        RatingPublicationInfo publication, Instant kickoffAt, int requiredTeamSize, Instant generatedAt, UUID generatedBy,
        ProposalHistoryDataValue history, ProposalLineupDataValue original, ProposalEvaluationDataValue evaluation) {
}
