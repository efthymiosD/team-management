package com.decoupledx.teammanagement.match.domain.port;

import java.time.OffsetDateTime;
import java.util.List;

/// The import row in the ports' language: resolved sides, an ISO-8601 offset
/// kick-off (CLIENT_OFFSET_V1), the row's history label and its content
/// fingerprint (the persisted cross-batch duplicate guard).
public record HistoricalResultDataValue(int sourceRow, String label, OffsetDateTime kickOff,
        int scoreA, int scoreB, int guestsA, int guestsB, String fingerprint,
        List<RecordedSideDataValue> sides) {

    public HistoricalResultDataValue {
        sides = List.copyOf(sides);
    }
}
