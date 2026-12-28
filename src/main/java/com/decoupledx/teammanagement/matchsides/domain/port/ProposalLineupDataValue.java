package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.List;
import java.util.UUID;

public record ProposalLineupDataValue(List<UUID> sideA, List<UUID> sideB, List<UUID> bench) {

    public ProposalLineupDataValue {
        sideA = sideA.stream().sorted().toList();
        sideB = sideB.stream().sorted().toList();
        bench = bench.stream().sorted().toList();
    }
}
