package com.decoupledx.teammanagement.match.domain.port;

import java.util.UUID;

public record PlayerSeasonResultsDataValue(UUID seasonId, long played, long wins, long draws) {
}
