package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo;

public record ShadowSelectionDataValue(
        String candidateVersion, RatingEstimateInfo guestDefault,
        ProposalLineupDataValue reference, ProposalEvaluationDataValue referenceEvaluation,
        ProposalLineupDataValue candidate, CandidateScoreDataValue candidateEvaluation) {}
