package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.UUID;

/// One captured close-roster entry: a member's vote ({@code profileId},
/// {@code votedAt}) or a fill-in guest ({@code profileId} and
/// {@code votedAt} NULL). {@code role} is a MatchRosterRole name —
/// SQUAD | QUEUE | GUEST.
public record MatchRosterEntryDataValue(UUID profileId, String fullName, Instant votedAt, String role) {
}
