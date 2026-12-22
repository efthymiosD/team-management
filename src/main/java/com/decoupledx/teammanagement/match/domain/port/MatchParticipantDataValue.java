package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.UUID;

/**
 * One frozen post-kick-off participant: the denormalized full name (history
 * survives profile edits and profile deletion — no profile FK by design,
 * D-P03/D-P13) plus the moment the participant opted in.
 */
public record MatchParticipantDataValue(UUID profileId, String fullName, Instant votedAt) {
}
