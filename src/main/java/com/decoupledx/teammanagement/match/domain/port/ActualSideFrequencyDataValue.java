package com.decoupledx.teammanagement.match.domain.port;

import java.util.UUID;

public record ActualSideFrequencyDataValue(UUID profileId, UUID teammateId, long together, long onA, long onB) {
}
