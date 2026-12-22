package com.decoupledx.teammanagement.competition.domain.port;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;

@Builder
public record SeasonDataValue(
        UUID id,
        UUID teamId,
        int sequence,
        Instant startedAt,
        Instant endedAt,
        UUID endedBy) {
}
