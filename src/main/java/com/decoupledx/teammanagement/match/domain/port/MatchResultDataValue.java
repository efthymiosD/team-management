package com.decoupledx.teammanagement.match.domain.port;


import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Builder;

@Builder
public record MatchResultDataValue(
        UUID id,
        UUID matchId,
        UUID teamId,
        UUID seasonId,
        String datasetId,
        Integer sourceRow,
        List<RecordedSideDataValue> sides,
        int scoreA,
        int scoreB,
        UUID createdBy,
        UUID updatedBy,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public MatchResultDataValue {
        sides = sides == null ? List.of() : List.copyOf(sides);
    }

    public MatchResultDataValue withSides(List<RecordedSideDataValue> sides) {
        return new MatchResultDataValue(id, matchId, teamId, seasonId, datasetId, sourceRow,
                sides, scoreA, scoreB, createdBy, updatedBy, createdAt, updatedAt, version);
    }
}
