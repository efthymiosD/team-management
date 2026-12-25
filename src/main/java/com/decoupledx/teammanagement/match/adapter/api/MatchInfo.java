package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A match as the API sees it. {@code votingOpen} = the
 * voting window is open ∧ the match is unconfirmed; {@code myBallot}/
 * {@code participantCount} are the acting viewer's ballot state and the live
 * opt-in count; {@code sideStructure} is the display-only mapping of the
 * stored size; {@code participants} is the frozen post-kick-off snapshot and
 * is NULL before kick-off (the live list is the count).
 */
public record MatchInfo(
        UUID id,
        String label,
        Instant startsAt,
        Instant votingClosesAt,
        boolean votingOpen,
        boolean myBallot,
        int participantCount,
        int requiredTeamSize,
        Integer durationMinutes,
        Instant matchEndInstant,
        boolean confirmed,
        String confirmationSource,
        String sideStructure,
        List<MatchParticipantInfo> participants) {
}
