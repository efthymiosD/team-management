package com.decoupledx.teammanagement.competition.domain.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port for seasons. The locking read serializes result writes
 * per team: every result mutation resolves + locks the open season row
 * before the recalculation, so concurrent team writes queue on the row
 * instead of racing the stats projection.
 */
public interface SeasonRepository {

    /** The team's OPEN season, created lazily as Season 1 when missing. */
    SeasonDataValue openByTeam(UUID teamId);

    /** The open season row FOR UPDATE (locking read; same lazy creation). */
    SeasonDataValue lockOpenByTeam(UUID teamId);

    Optional<SeasonDataValue> find(UUID seasonId);
}
