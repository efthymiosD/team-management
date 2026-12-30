package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotCloseApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotCloseInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.*;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/// The consolidated ballot-close worker and the proposal writers' close
/// record. ONE tick handles: the close time (regardless of count), the
/// close-time auto-confirm (SOFT\_LOCKED only, largest met preset) and
/// the automatic cancel at start. A close CAPTURES the roster (a re-close
/// replaces the record) and publishes [MatchBallotClosed] — the
/// event's closedAt distinguishes a redelivery of the same close from a new
/// one.
@Slf4j
@RequiredArgsConstructor
class MatchBallotCloseService implements MatchBallotCloseApi, MatchBallotCloseJobs {

    private static final int BATCH_SIZE = 64;

    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchBallotCloseRepository closes;
    private final MatchResultRepository results;
    private final MatchBallotSettings settings;
    private final DomainEventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    @Override
    public void runDue() {
        closeDueBallots();
        cancelDueMatches();
    }

    private void closeDueBallots() {
        for (UUID matchId : closes.dueCloses(clock.instant(), BATCH_SIZE)) {
            try {
                closeOne(matchId);
            } catch (RuntimeException failure) {
                log.warn("Ballot close for match {} will retry ({})", matchId,
                        failure.getClass().getSimpleName());
            }
        }
    }

    private void closeOne(UUID matchId) {
        tx.run(() -> {
            MatchDataValue match = matches.lock(matchId);
            if (match == null || !MatchStatus.DRAFT.name().equals(match.status())
                    || BallotState.CLOSED.name().equals(match.ballotState())) {
                return null;
            }
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            if (now.isBefore(match.votingClosesAt())) {
                return null;
            }
            var aggregate = Match.from(match);
            int votes = ballots.ballotCounts(List.of(matchId)).getOrDefault(matchId, 0);
            var liveRoster = ballots.liveRosters(List.of(matchId))
                    .getOrDefault(matchId, List.of()).stream()
                    .filter(row -> row.fullName() != null).toList();
            var confirmedSize = settings.largestMet(votes);
            // The close-time auto-confirm: SOFT_LOCKED only — an OPEN ballot
            // never auto-confirms (it stays DRAFT).
            if (BallotState.SOFT_LOCKED.name().equals(match.ballotState())) {
                confirmedSize.ifPresent(size -> aggregate.confirmAuto(size, now));
            }
            aggregate.closeBallot();
            matches.save(aggregate.toData());
            closes.capture(matchId, now,
                    new MatchCloseRosters(liveRoster, confirmedSize.orElse(null)).roster());
            events.publish(new MatchBallotClosed(match.teamId(), matchId, now));
            return null;
        });
    }

    private void cancelDueMatches() {
        for (UUID matchId : closes.dueAutoCancels(clock.instant(), BATCH_SIZE)) {
            try {
                cancelOne(matchId);
            } catch (RuntimeException failure) {
                log.warn("Automatic cancel for match {} will retry ({})", matchId,
                        failure.getClass().getSimpleName());
            }
        }
    }

    private void cancelOne(UUID matchId) {
        tx.run(() -> {
            MatchDataValue match = matches.lock(matchId);
            if (match == null || !MatchStatus.DRAFT.name().equals(match.status())
                    || clock.instant().isBefore(match.startsAt())) {
                return null;
            }
            var aggregate = Match.from(match);
            aggregate.cancel(clock.instant().truncatedTo(ChronoUnit.MICROS));
            matches.save(aggregate.toData());
            return null;
        });
    }

    @Override
    public Optional<MatchBallotCloseInfo> closeRecord(UUID teamId, UUID matchId) {
        return closes.closeRecord(teamId, matchId).map(this::info);
    }

    private MatchBallotCloseInfo info(MatchBallotCloseDataValue record) {
        List<MatchParticipantInfo> members = record.roster().stream()
                .filter(entry -> entry.profileId() != null)
                .map(entry -> new MatchParticipantInfo(entry.profileId(), entry.fullName(),
                        entry.votedAt()))
                .toList();
        return new MatchBallotCloseInfo(record.matchId(), record.teamId(), record.closedAt(),
                record.kickoffAt(), record.confirmedSize(), members);
    }

    @Override
    public boolean lockProposalWindow(UUID teamId, UUID matchId) {
        var match = matches.lock(matchId);
        if (match == null || !match.teamId().equals(teamId)) {
            throw new BusinessException(ErrorCode.MATCH_NOT_FOUND);
        }
        // A recorded result closes the window for good; a CANCELLED or
        // COMPLETED match never admits proposal writes either.
        boolean openLifecycle = MatchStatus.DRAFT.name().equals(match.status())
                || MatchStatus.CONFIRMED.name().equals(match.status());
        return openLifecycle && !closes.proposalClosed(matchId) && results.findByMatch(matchId).isEmpty();
    }
}
