package com.decoupledx.teammanagement.match.adapter.api;

import java.time.OffsetDateTime;
import java.util.List;

/// One trusted import row (FEAT-003): a completed game with an ISO-8601
/// OFFSET kick-off (always resolved — the CLIENT_OFFSET_V1 played-time
/// policy), already-resolved side participants and the content fingerprint
/// persisted for the cross-batch duplicate guard. No tournament flag —
/// tournament rows are rejected upstream, whole batch.
public record HistoricalResultInfo(int sourceRow, String label, OffsetDateTime kickOff,
        int scoreA, int scoreB, int guestsA, int guestsB, String fingerprint,
        List<ResultParticipantInfo> sideA, List<ResultParticipantInfo> sideB) {

    public HistoricalResultInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
