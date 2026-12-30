package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

/// One match-history record as the page renders it: the date box + label +
/// kick-off line, the season, the score as the visual anchor, and the two
/// squad zones as PLAIN-TEXT name chips — NO profile links or paths
/// (BV-116). The names are the recorded snapshots.
record HistoryRecordView(
        UUID matchId,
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
        List<String> sideB) {

    HistoryRecordView {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
