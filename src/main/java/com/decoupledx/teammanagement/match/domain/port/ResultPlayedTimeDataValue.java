package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;

public record ResultPlayedTimeDataValue(String sourceLocal, String zone, String policy, Instant instant) {}
