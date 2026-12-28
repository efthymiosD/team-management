package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalGenerationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import java.util.List;

record GeneratedProposal(ProposalGenerationDataValue generation, List<ProposalStrengthDataValue> strengths) {
    GeneratedProposal {
        strengths = List.copyOf(strengths);
    }
}
