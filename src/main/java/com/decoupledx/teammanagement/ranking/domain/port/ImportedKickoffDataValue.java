package com.decoupledx.teammanagement.ranking.domain.port;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/// One already-recorded row found by kick-off instant (FEAT-003 D12):
/// `appMatch` rows (a live Match's recorded result) are SKIP-ONLY — an
/// import never replaces them; imported dataset rows are REPLACEable.
/// `sides` carries the row's preserved name→profile mapping (the REPLACE
/// resolution's historical tier).
public record ImportedKickoffDataValue(UUID resultId, Instant kickOff, String label,
        int scoreA, int scoreB, boolean appMatch, UUID seasonId, Map<String, UUID> sides) {

    public ImportedKickoffDataValue {
        sides = sides == null ? Map.of() : Map.copyOf(sides);
    }
}
