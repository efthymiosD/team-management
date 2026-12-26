package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.util.UUID;

public record PreparedClaimInfo(UUID pendingProfileId, UUID accountId) {
}
