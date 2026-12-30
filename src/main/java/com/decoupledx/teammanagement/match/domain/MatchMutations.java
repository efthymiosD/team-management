package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/// The state machine's shared mutation plumbing (evaluated in one place):
/// the locking read (the serialization point), the kick-off precedence
/// gate, the live vote count and the post-mutation view facts.
@RequiredArgsConstructor
class MatchMutations {

    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchViewsService views;

    /// The locking read — re-evaluate the state machine only AFTER it.
    MatchDataValue lockedMatch(UUID teamId, UUID matchId) {
        MatchDataValue match = matches.lock(matchId);
        if (match == null || !match.teamId().equals(teamId)) {
            throw new BusinessException(ErrorCode.MATCH_NOT_FOUND);
        }
        return match;
    }

    /// Every ballot/confirm/cancel mutation reports kick-off first.
    static void requireBeforeKickOff(MatchDataValue match, Instant now) {
        if (!now.isBefore(match.startsAt())) {
            throw new BusinessException(ErrorCode.MATCH_KICKED_OFF);
        }
    }

    /// The live vote count, read inside the mutation's tx.
    int optIns(UUID matchId) {
        return ballots.ballotCounts(List.of(matchId)).getOrDefault(matchId, 0);
    }

    /// The post-mutation member-facing view (mutations are pre-kick-off).
    MatchInfo view(MatchDataValue post, UUID viewerProfileId, Instant now) {
        return views.detail(post,
                ballots.ballotMatchIdsOf(List.of(post.id()), viewerProfileId).contains(post.id()),
                optIns(post.id()), ballots.liveRosters(List.of(post.id()))
                        .getOrDefault(post.id(), List.of()), null, now);
    }
}
