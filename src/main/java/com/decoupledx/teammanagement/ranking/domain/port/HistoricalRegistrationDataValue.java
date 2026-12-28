package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

public record HistoricalRegistrationDataValue(UUID seasonId, UUID profileId, long order, String fullName) {}
