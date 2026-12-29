package com.decoupledx.teammanagement.matchsides.domain.port;

import java.time.Instant;

public record ShadowObservationDataValue(String status, Instant observedAt, ShadowSelectionDataValue selection) {}
