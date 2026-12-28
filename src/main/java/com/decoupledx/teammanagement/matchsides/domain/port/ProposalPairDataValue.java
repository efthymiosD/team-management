package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.UUID;

public record ProposalPairDataValue(UUID first, UUID second, long together) {
}
