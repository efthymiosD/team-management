package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.UUID;

public record PreparedClaimDataValue(UUID pendingProfileId, UUID accountId) {
}
