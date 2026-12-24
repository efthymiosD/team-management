package com.decoupledx.teammanagement.season.domain.port;

import java.time.Instant;
import java.util.List;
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

    /** The open season row FOR UPDATE, WITHOUT lazy creation (the end path). */
    Optional<SeasonDataValue> lockOpenExisting(UUID teamId);

    /**
     * Closes the season (guarded — the row must still be open; the caller
     * holds its lock) and stamps who ended it.
     */
    void markEnded(UUID seasonId, UUID endedBy, Instant now);

    /** The team's seasons, oldest first (the open one included). */
    List<SeasonDataValue> seasonsOfTeam(UUID teamId);

    Optional<SeasonDataValue> find(UUID seasonId);
}
