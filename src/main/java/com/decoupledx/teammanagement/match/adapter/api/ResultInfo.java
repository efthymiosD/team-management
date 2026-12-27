package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;
import java.util.UUID;

/**
 * A recorded match result as the API sees it: the final score, both sides
 * with their snapshotted names, the season the write was stamped with, and
 * the optimistic-locking version (the edit conflict guard).
 */
public record ResultInfo(
        UUID resultId,
        UUID matchId,
        UUID seasonId,
        int scoreA,
        int scoreB,
        List<ResultParticipantInfo> sideA,
        List<ResultParticipantInfo> sideB,
        long version,
        long guestsA,
        long guestsB,
        long headcountA,
        long headcountB) {
}
