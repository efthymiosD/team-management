package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;

public record LegacyGameDataValue(int row, String sourceLocal, String isoLocal, boolean tournament,
        int scoreA, int scoreB, int guestsA, int guestsB, List<String> sideA, List<String> sideB) {

    public LegacyGameDataValue {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
