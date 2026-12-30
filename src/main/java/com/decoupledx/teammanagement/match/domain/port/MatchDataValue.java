package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.UUID;

/// The match row's data shape (the language of the persistence port).
/// {@code status}/{@code ballotState} are the MatchStatus/BallotState names;
/// {@code confirmedAt} + {@code confirmationSource} (AUTO|MANUAL) +
/// {@code confirmedSize} are the confirmation columns — all NULL while
/// unconfirmed; {@code cancelledAt} stamps the cancel (admin or automatic).
public record MatchDataValue(
        UUID id,
        UUID teamId,
        String label,
        Instant startsAt,
        Instant votingClosesAt,
        String closesPreset,
        String status,
        String ballotState,
        Integer confirmedSize,
        Integer durationMinutes,
        Instant confirmedAt,
        String confirmationSource,
        Instant cancelledAt,
        UUID createdBy,
        Instant createdAt,
        Instant lockedAt) {
}
