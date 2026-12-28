package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.UUID;

public record ProposalRotationDataValue(UUID profileId, long onA, long onB) {
}
