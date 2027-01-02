package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/// Phase L (lineups) of the two-phase result entry: the pool/side chip
/// boards, the native multi-selects they enhance (the keyboard/no-JS truth —
/// every change writes back to the SAME fields), the per-side guest counters
/// and the two submit intents (prefill / confirm). A pre-rendered draft from
/// a failed submit re-renders exactly these values (input-preservation rule).
record ResultBoardView(
        UUID teamId,
        UUID matchId,
        List<ResultChipView> pool,
        List<ResultChipView> sideA,
        List<ResultChipView> sideB,
        List<ResultChipView> options,
        List<String> sideAIds,
        List<String> sideBIds,
        String scoreA,
        String scoreB,
        String guestsA,
        String guestsB,
        int guestBound,
        boolean canPrefill,
        String assignHint,
        String arrowHint,
        String guestLimitHint,
        String prefillNote,
        Map<String, String> fieldErrors) {

    ResultBoardView {
        pool = List.copyOf(pool);
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
        options = List.copyOf(options);
        sideAIds = List.copyOf(sideAIds);
        sideBIds = List.copyOf(sideBIds);
        fieldErrors = Map.copyOf(fieldErrors);
    }
}
