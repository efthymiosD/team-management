package com.decoupledx.teammanagement.match.adapter.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/// One member-facing match-history record (REQ-24 + FEAT-003): the recorded
/// score, the season the result belongs to and the exact final squads —
/// snapshot names, so members removed later stay visible. `matchId` is NULL
/// and `imported` true for batch-imported rows (no match page exists — NO
/// detail navigation for them); app rows carry the match id with
/// `imported` false. NO links or paths to player profiles (the view layer
/// must not add any). The MVP/top-3 fields are reserved room, added later.
/// `guestsA`/`guestsB` are the per-side guest-slot counts as STORED (balanced
/// at record/import time); zero guests render nothing in the view.
/// `powerA`/`powerB` are the member-visible per-side CURRENT power totals
/// (FEAT-004): server-computed, guests excluded, and omitted when hidden.
public record MatchHistoryInfo(
        UUID matchId,
        boolean imported,
        String label,
        Instant startsAt,
        UUID seasonId,
        int seasonSequence,
        int scoreA,
        int scoreB,
        List<ResultParticipantInfo> sideA,
        List<ResultParticipantInfo> sideB,
        long guestsA,
        long guestsB,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer powerA,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer powerB) {

    public MatchHistoryInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
