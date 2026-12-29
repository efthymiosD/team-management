package com.decoupledx.teammanagement.match.adapter.api;

import java.util.UUID;

public record ActualSideFrequencyInfo(UUID profileId, UUID teammateId, long together, long onA, long onB) {
}
