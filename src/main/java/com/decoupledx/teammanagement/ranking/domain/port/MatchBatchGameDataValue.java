package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;

/// One submitted completed game (FEAT-003): names are resolved inside the
/// ranking domain; `row` is the 1-based position in the submitted batch (the
/// source row on match_results and the honest conflict/validation pointer).
/// `tournament` rows are rejected with the whole batch (decision D2).
public record MatchBatchGameDataValue(int row, String label, String kickOff, boolean tournament,
        int scoreA, int scoreB, int guestsA, int guestsB, List<String> sideA, List<String> sideB) {

    public MatchBatchGameDataValue {
        sideA = sideA == null ? List.of() : List.copyOf(sideA);
        sideB = sideB == null ? List.of() : List.copyOf(sideB);
    }
}
