package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/// A match as the API sees it. {@code status} is the lifecycle (DRAFT /
/// CONFIRMED / CANCELLED / COMPLETED), {@code ballotState} the voting state
/// (OPEN / SOFT_LOCKED / CLOSED); {@code votingOpen} = a DRAFT match whose
/// ballot accepts votes until its close instant. {@code voters} are the live
/// ballots in vote-time order (timestamps visible to everyone who can see
/// the voting); {@code participants} is the post-kick-off snapshot and is
/// NULL before kick-off. {@code sideStructure} derives from the resolved
/// preset once confirmed.
public record MatchInfo(
        UUID id,
        String label,
        Instant startsAt,
        Instant votingClosesAt,
        String status,
        String ballotState,
        boolean votingOpen,
        boolean myBallot,
        int participantCount,
        Integer confirmedSize,
        Integer durationMinutes,
        Instant matchEndInstant,
        boolean confirmed,
        String confirmationSource,
        Instant cancelledAt,
        String sideStructure,
        List<MatchParticipantInfo> voters,
        List<MatchParticipantInfo> participants) {

    public MatchInfo {
        voters = voters == null ? List.of() : List.copyOf(voters);
        participants = participants == null ? null : List.copyOf(participants);
    }
}
