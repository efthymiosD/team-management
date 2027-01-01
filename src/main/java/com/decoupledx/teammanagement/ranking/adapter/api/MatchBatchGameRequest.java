package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.List;

/// One submitted completed game (FEAT-003): `kickOff` is an ISO-8601
/// date-time WITH an offset (always resolved — CLIENT_OFFSET_V1); `label` is
/// the optional history label; sides are player names (current team members
/// match first, unknown names become historical profiles). Tournament rows
/// are rejected with the whole batch.
public record MatchBatchGameRequest(String label, String kickOff, boolean tournament,
        int scoreA, int scoreB, int guestsA, int guestsB, List<String> sideA, List<String> sideB) {
}
