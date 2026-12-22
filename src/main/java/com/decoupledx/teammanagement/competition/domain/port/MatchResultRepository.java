package com.decoupledx.teammanagement.competition.domain.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port for recorded results (app-recorded and legacy-imported
 * alike) with their snapshotted sides.
 */
public interface MatchResultRepository {

    MatchResultDataValue save(MatchResultDataValue result);

    Optional<MatchResultDataValue> findByMatch(UUID matchId);

    Optional<MatchResultDataValue> find(UUID resultId);

    /** The team's results with their sides, any season (the recalc's source). */
    List<MatchResultDataValue> findByTeam(UUID teamId);

    /** The season's results with their sides (the season recalc's source). */
    List<MatchResultDataValue> findBySeason(UUID seasonId);

    void delete(MatchResultDataValue result);
}
