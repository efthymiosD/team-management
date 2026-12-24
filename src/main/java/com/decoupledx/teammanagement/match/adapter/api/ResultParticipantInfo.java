package com.decoupledx.teammanagement.match.adapter.api;

import java.util.UUID;

/**
 * One participant on a recorded result side: the profile id plus the name
 * snapshotted from the match's frozen roster at record time.
 */
public record ResultParticipantInfo(UUID profileId, String fullName) {
}
