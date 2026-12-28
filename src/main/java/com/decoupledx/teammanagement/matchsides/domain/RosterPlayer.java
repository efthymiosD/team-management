package com.decoupledx.teammanagement.matchsides.domain;

import java.time.Instant;
import java.util.UUID;

record RosterPlayer(UUID profileId, String fullName, Instant votedAt) {
}
