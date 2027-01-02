package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/// Phase S (score) of the two-phase result entry: the confirmed lineups as
/// read-only chips, the guest counters as carried fields and the score
/// inputs. ONE form: the single submit posts the COMPLETE result (sides +
/// guests + score) atomically through the existing recording contract; the
/// second intent (change lineups) returns to Phase L with the draft carried.
record ResultScoreView(
        UUID teamId,
        UUID matchId,
        List<ResultChipView> sideA,
        List<ResultChipView> sideB,
        int guestsA,
        int guestsB,
        String headcounts,
        String scoreA,
        String scoreB,
        Map<String, String> fieldErrors) {

    ResultScoreView {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
        fieldErrors = Map.copyOf(fieldErrors);
    }
}
