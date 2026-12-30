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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/// The participation-voting use case. One tx per mutation: take the match
/// row's locking read (the serialization point), re-evaluate the state machine
/// post-lock, then act. Voting is possible in OPEN and SOFT_LOCKED (the
/// smallest active preset met — over-voting allowed); a CLOSED ballot rejects
/// and stays closed — member removals are blocked while a match is unresolved.
/// Constraint races NEVER recover mid-transaction (the 23P01 flow ends with
/// the translated 409 — AGENTS.md aborted-transaction rule).
@RequiredArgsConstructor
class MatchBallotServiceImpl implements MatchBallotService {

    private final MatchPermissionsService permissions;
    private final MatchMutations mutations;
    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchBallotSettings settings;
    private final Clock clock;
    private final TransactionRunner tx;

    @Override
    public MatchInfo optIn(UUID teamId, UUID matchId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant();
            MatchMutations.requireBeforeKickOff(match, now);
            requireMutable(match);
            requireOpenWindow(match, now);
            ballots.record(matchId, viewer, now.truncatedTo(ChronoUnit.MICROS));
            int votes = mutations.optIns(matchId);
            var aggregate = Match.from(match);
            // Inclusive: the vote reaching the smallest active preset marks
            // the ballot SOFT_LOCKED (a UI signal — over-voting continues).
            if (BallotState.OPEN.name().equals(match.ballotState())
                    && votes >= settings.smallestPreset()) {
                aggregate.ballotToSoftLocked();
                matches.save(aggregate.toData());
            }
            return mutations.view(aggregate.toData(), viewer, now);
        });
    }

    @Override
    public void optOut(UUID teamId, UUID matchId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant();
            MatchMutations.requireBeforeKickOff(match, now);
            requireMutable(match);
            requireOpenWindow(match, now);
            if (!ballots.remove(matchId, viewer)) {
                throw new BusinessException(ErrorCode.NO_BALLOT_RECORDED);
            }
            int votes = mutations.optIns(matchId);
            // Uneven rule: the withdrawal dropped the count below the met
            // preset level — the ballot returns to OPEN.
            if (BallotState.SOFT_LOCKED.name().equals(match.ballotState())
                    && votes < settings.smallestPreset()) {
                var aggregate = Match.from(match);
                aggregate.ballotToOpen();
                matches.save(aggregate.toData());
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

    private static void requireMutable(MatchDataValue match) {
        if (!MatchStatus.DRAFT.name().equals(match.status())) {
            throw new BusinessException(ErrorCode.VOTING_CLOSED);
        }
    }
}
