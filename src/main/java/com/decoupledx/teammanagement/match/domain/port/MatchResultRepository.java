package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port for recorded results (app-recorded and legacy-imported
 * alike) with their snapshotted sides. The app-results partial unique on
 * {@code match_id} is the one-result-per-match guard; the adapter translates
 * its constraint race to the honest 409.
 */
public interface MatchResultRepository {

    MatchResultDataValue saveAppResult(MatchResultDataValue result, Instant playedAt);

    void saveHistoricalResult(MatchResultDataValue result, ResultPlayedTimeDataValue time, boolean tournament);

    Optional<MatchResultDataValue> findByMatch(UUID matchId);

    Optional<MatchResultDataValue> find(UUID resultId);

    /** The season's results with their sides, in recorded order (recalc source). */
    List<MatchResultDataValue> findBySeason(UUID seasonId);

    /** The team's results with their sides, in recorded order (recompute read). */
    List<MatchResultDataValue> findByTeam(UUID teamId);

    List<ActualSideFrequencyDataValue> actualSideHistory(UUID teamId, List<UUID> profileIds);

    List<PlayerSeasonResultsDataValue> countPlayerResultsBySeason(UUID teamId, UUID profileId);

    /** The results of the given matches, keyed by match id (card display). */
    Map<UUID, MatchResultDataValue> findByMatchIds(Collection<UUID> matchIds);

    /**
     * The version-guarded score edit: bumps {@code version} only when the
     * row still carries {@code expectedVersion}. Returns null when the
     * version raced — the caller surfaces the honest edit-conflict 409.
     */
    MatchResultDataValue editScores(UUID resultId, int scoreA, int scoreB, UUID editedBy,
            Instant editedAt, long expectedVersion);

    void delete(UUID resultId);
}
