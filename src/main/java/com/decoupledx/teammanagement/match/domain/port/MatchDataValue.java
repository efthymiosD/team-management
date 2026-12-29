package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;

@Builder
public record MatchDataValue(
        UUID id,
        UUID teamId,
        String label,
        Instant startsAt,
        Instant votingClosesAt,
        String closesPreset,
        Integer requiredTeamSize,
        Integer durationMinutes,
        Instant confirmedAt,
        String confirmationSource,
        UUID createdBy,
        Instant createdAt,
        Instant lockedAt,
        Instant ballotFreezeAt) {
}
