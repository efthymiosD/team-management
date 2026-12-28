package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;

public record HistoricalResultInfo(int sourceRow, String sourceLocal, String isoLocal, boolean tournament,
        int scoreA, int scoreB, int guestsA, int guestsB,
        List<ResultParticipantInfo> sideA, List<ResultParticipantInfo> sideB) {

    public HistoricalResultInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
