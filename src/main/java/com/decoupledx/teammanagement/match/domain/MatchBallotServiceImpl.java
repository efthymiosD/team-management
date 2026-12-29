package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/// The participation-voting use case. One tx per mutation: take the match
/// row's locking read (the serialization point), re-evaluate the state machine
/// post-lock, then act. Constraint races NEVER recover mid-transaction (the
/// 23P01 flow ends with the translated 409 — AGENTS.md aborted-transaction
/// rule).
@RequiredArgsConstructor
class MatchBallotServiceImpl implements MatchBallotService {

    private final MatchPermissionsService permissions;
    private final MatchMutations mutations;
    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchViewsService views;
    private final Clock clock;
    private final TransactionRunner tx;
    private final Duration freezeLead;

    @Override
    public MatchInfo optIn(UUID teamId, UUID matchId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant();
            MatchMutations.requireBeforeKickOff(match, now);
            MatchMutations.requireBeforeBallotFreeze(match, now);
            requireOpenWindow(match, now);
            if (match.confirmedAt() != null) {
                throw new BusinessException(ErrorCode.MATCH_ALREADY_CONFIRMED);
            }
            ballots.record(matchId, viewer, now.truncatedTo(ChronoUnit.MICROS));
            int optIns = mutations.optIns(matchId);
            MatchDataValue post = match;
            if (optIns >= match.requiredTeamSize()) {
                // Inclusive: the size-th opt-in confirms lazily (source
                // QUORUM) in the SAME tx — further opt-ins see the
                // confirmation (rule 5).
                Match aggregate = Match.from(match);
                aggregate.confirm(MatchConfirmationSource.QUORUM, now, freezeLead);
                post = matches.save(aggregate.toData());
            }
            return views.detail(post, true, optIns, null, now);
        });
    }

    @Override
    public void optOut(UUID teamId, UUID matchId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant();
            MatchMutations.requireBeforeKickOff(match, now);
            MatchMutations.requireBeforeBallotFreeze(match, now);
            requireOpenWindow(match, now);
            if (!ballots.remove(matchId, viewer)) {
                throw new BusinessException(ErrorCode.NO_BALLOT_RECORDED);
            }
            if (match.confirmedAt() != null) {
                // The retraction de-confirms — the guarded UPDATE runs in
                // the SAME tx as the delete; the match row lock makes
                // the ordering race structurally impossible.
                matches.deConfirm(matchId);
            }
            return null;
        });
    }

    /// The window (inclusive close) — the kick-off gate ran first.
    private static void requireOpenWindow(MatchDataValue match, Instant now) {
        if (!now.isBefore(match.votingClosesAt())) {
            throw new BusinessException(ErrorCode.VOTING_CLOSED);
        }
    }
}
