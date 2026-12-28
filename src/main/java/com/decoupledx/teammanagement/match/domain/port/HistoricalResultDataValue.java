package com.decoupledx.teammanagement.match.domain.port;

import java.util.List;

public record HistoricalResultDataValue(int sourceRow, String sourceLocal, String isoLocal, boolean tournament,
        int scoreA, int scoreB, int guestsA, int guestsB, List<RecordedSideDataValue> sides) {

    public HistoricalResultDataValue {
        sides = List.copyOf(sides);
    }
}
