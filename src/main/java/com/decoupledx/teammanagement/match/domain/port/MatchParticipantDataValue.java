package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.UUID;

/// A live ballot or a frozen opt-in. The live name may be missing if the profile was deleted.
public record MatchParticipantDataValue(UUID profileId, String fullName, Instant votedAt) {
}
