package com.decoupledx.teammanagement.match.adapter.api;

import java.util.UUID;

public record PlayerSeasonResultsInfo(UUID seasonId, long played, long wins, long draws) {
}
