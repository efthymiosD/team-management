package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Builder;

/// A recorded result in the ports' language. Exactly one identity is present:
/// an app result (`matchId`) or an imported one (`datasetId` + `sourceRow`).
/// `importLabel` is the history label of an imported row (null on app rows);
/// `importFingerprint` is the persisted cross-batch duplicate guard (imported
/// rows only); `playedAt` is the resolved played instant (the read path's
/// history sort key — never written through this record, only populated by
/// the adapter).
@Builder
public record MatchResultDataValue(
        UUID id,
        UUID matchId,
        UUID teamId,
        UUID seasonId,
        String datasetId,
        Integer sourceRow,
        String importLabel,
        String importFingerprint,
        List<RecordedSideDataValue> sides,
        int scoreA,
        int scoreB,
        UUID createdBy,
        UUID updatedBy,
        Instant createdAt,
        Instant updatedAt,
        long version,
        long guestsA,
        long guestsB,
        Instant playedAt) {

    public MatchResultDataValue {
        sides = sides == null ? List.of() : List.copyOf(sides);
    }

    public MatchResultDataValue withSides(List<RecordedSideDataValue> sides) {
        return new MatchResultDataValue(id, matchId, teamId, seasonId, datasetId, sourceRow,
                importLabel, importFingerprint, sides, scoreA, scoreB, createdBy, updatedBy,
                createdAt, updatedAt, version, guestsA, guestsB, playedAt);
    }

    public MatchResultDataValue withGuests(long a, long b) {
        if (a == guestsA && b == guestsB) {
            return this;
        }
        return new MatchResultDataValue(id, matchId, teamId, seasonId, datasetId, sourceRow,
                importLabel, importFingerprint, sides, scoreA, scoreB, createdBy, updatedBy,
                createdAt, updatedAt, version, a, b, playedAt);
    }
}
