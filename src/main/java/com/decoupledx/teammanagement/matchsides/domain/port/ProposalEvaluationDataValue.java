package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingForecastInfo;

public record ProposalEvaluationDataValue(ProposalScoreDataValue score, RatingForecastInfo forecast) {
}
