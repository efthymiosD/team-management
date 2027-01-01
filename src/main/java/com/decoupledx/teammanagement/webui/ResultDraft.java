package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/// The result-entry disclosure's submitted-but-rejected draft: the RAW posted
/// values re-render into the score inputs, side selects and guest counters
/// for the SAME match (the input-preservation rule). `confirmed` marks a
/// draft that passed the Phase L all-or-nothing confirmation — Phase S only
/// renders from a confirmed draft.
record ResultDraft(UUID matchId, String scoreA, String scoreB,
        List<String> sideA, List<String> sideB, String guestsA, String guestsB,
        boolean confirmed, Map<String, String> fieldErrors) {

    static final String FIELD_SIDES = "sides";

    ResultDraft {
        sideA = sideA == null ? List.of() : List.copyOf(sideA);
        sideB = sideB == null ? List.of() : List.copyOf(sideB);
        fieldErrors = fieldErrors == null ? Map.of() : Map.copyOf(fieldErrors);
    }

    /// The raw posted draft (unconfirmed — Phase L).
    static ResultDraft raw(UUID matchId, String scoreA, String scoreB,
            List<String> sideA, List<String> sideB, String guestsA, String guestsB,
            Map<String, String> fieldErrors) {
        return new ResultDraft(matchId, scoreA, scoreB, sideA, sideB, guestsA, guestsB,
                false, fieldErrors);
    }
}
