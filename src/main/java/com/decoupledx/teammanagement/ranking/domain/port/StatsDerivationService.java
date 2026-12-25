package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

/**
 * Inbound port for the standings derivation (recompute-from-source): the
 * (team, season) rows are rebuilt from a synchronous read of match's
 * results — the entry point the legacy import uses synchronously and the
 * Result* reactions call after commit.
 */
public interface StatsDerivationService {

    void recomputeSeasonStandings(UUID teamId, UUID seasonId);
}
