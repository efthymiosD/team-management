package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalScoreDataValue;

record ScoredLineup(ProposalLineupDataValue lineup, ProposalScoreDataValue score) {
}
