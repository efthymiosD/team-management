package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/// One member-facing match-history record (REQ-24): the recorded score, the
/// season the result belongs to and the exact final squads — snapshot
/// names, so members removed later stay visible. NO links or paths to player
/// profiles (the view layer must not add any). The MVP/top-3 fields are
/// reserved room, added later.
public record MatchHistoryInfo(
        UUID matchId,
        String label,
        Instant startsAt,
        UUID seasonId,
        int seasonSequence,
        int scoreA,
        int scoreB,
        List<ResultParticipantInfo> sideA,
        List<ResultParticipantInfo> sideB) {

    public MatchHistoryInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
