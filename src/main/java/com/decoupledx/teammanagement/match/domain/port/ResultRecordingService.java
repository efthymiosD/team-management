package com.decoupledx.teammanagement.match.domain.port;

import java.util.List;
import java.util.UUID;

/**
 * Inbound port for post-match actual sides and scores, score-only corrections,
 * deletion and member reads.
 */
public interface ResultRecordingService {

    MatchResultDataValue record(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB, int guestsA, int guestsB);

    /**
     * The version-guarded score edit: null when the version raced — the
     * adapter surfaces the honest {@code RESULT_EDIT_CONFLICT} 409.
     */
    MatchResultDataValue edit(UUID teamId, UUID matchId, int scoreA, int scoreB, long version);

    /**
     * Admin-only deletion; returns the deleted result's data (the season
     * stamp routes the recompute reactions).
     */
    MatchResultDataValue delete(UUID teamId, UUID matchId);

    /**
     * One match's recorded result (member-gated); an unknown or foreign
     * match is a {@code RESULT_NOT_FOUND} business error.
     */
    MatchResultDataValue byMatch(UUID teamId, UUID matchId);
}
