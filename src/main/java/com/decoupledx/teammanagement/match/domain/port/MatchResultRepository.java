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

    /// Imported dataset row (batch identity + fingerprint + label); the
    /// played time is always resolved (CLIENT_OFFSET_V1). Both constraint
    /// races — the fingerprint/dataset-row unique indexes — translate to the
    /// honest 409 INSIDE the caller's transaction (aborted-tx rule).
    void saveImportedResult(MatchResultDataValue result, ResultPlayedTimeDataValue time);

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

    /**
     * Overwrites an imported dataset row in place (score, label, guests,
     * played time, sides — the confirmed kick-off-conflict REPLACE):
     * row identity (id, dataset_id, source_row), the season stamp and the
     * created_* facts are PRESERVED; version bumps. Returns false when the
     * row is not an imported dataset row — an app Match row is never replaced.
     */
    boolean replaceImported(UUID resultId, MatchResultDataValue content,
            ResultPlayedTimeDataValue time);

    void delete(UUID resultId);
}
