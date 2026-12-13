package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.UUID;

/**
 * One frozen post-kick-off participant: the denormalized name snapshot
 * (D-P13 — confirmation-independent, stable under later profile edits) plus
 * the moment the participant opted in.
 */
public record MatchParticipantInfo(UUID profileId, String fullName, Instant votedAt) {
}
