package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

/// Rebuilds the affected season and the team's career totals from the same
/// persisted results snapshot, after taking the team projection lock.
public interface StatsDerivationService {

    void refreshResultProjections(UUID teamId, UUID seasonId);
}
