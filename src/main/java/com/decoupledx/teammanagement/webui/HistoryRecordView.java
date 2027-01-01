package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

/// One match-history record as the page renders it: the date box + label +
/// kick-off line, the season, the score as the visual anchor, and the two
/// squad zones as PLAIN-TEXT name chips — NO profile links or paths
/// (BV-116). The names are the recorded snapshots. `guestsAText`/`guestsBText`
/// are the pre-rendered per-side guest counts (null when the side has none —
/// zero guests render no indicator). `imported` marks a
/// batch-imported row (no match page exists — no detail navigation); the
/// title falls back to the default label when the row carries none.
/// `powerA`/`powerB` are the server-computed per-side totals (null → no
/// power chip renders; the payload's own visibility gate).
record HistoryRecordView(
        UUID matchId,
        boolean imported,
        String title,
        String boxDay,
        String boxMonth,
        String kickOffIso,
        String kickOffDisplay,
        String kickOffOffset,
        String seasonText,
        int scoreA,
        int scoreB,
        List<String> sideA,
        List<String> sideB,
        String guestsAText,
        String guestsBText,
        Integer powerA,
        Integer powerB) {

    HistoryRecordView {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
