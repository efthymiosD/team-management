package com.decoupledx.teammanagement.match.domain.port;

import java.util.List;
import java.util.UUID;

/**
 * Inbound port for match results: recording (admin, post-kick-off, sides
 * from the frozen snapshot), version-guarded score edits, deletion and the
 * member read. Every mutation recalculates the ranking projections inside
 * its transaction and stamps the team's open season at write time.
 */
public interface ResultRecordingService {

    MatchResultDataValue record(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB);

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
