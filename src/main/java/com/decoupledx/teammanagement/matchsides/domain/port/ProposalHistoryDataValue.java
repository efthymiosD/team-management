package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.List;

public record ProposalHistoryDataValue(List<ProposalPairDataValue> pairs, List<ProposalRotationDataValue> rotations) {

    public ProposalHistoryDataValue {
        pairs = List.copyOf(pairs);
        rotations = List.copyOf(rotations);
    }
}
