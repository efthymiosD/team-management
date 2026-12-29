package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFrozen;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeJobs;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RequiredArgsConstructor
class MatchBallotFreezeService implements MatchBallotFreezeApi, MatchBallotFreezeJobs {

    private static final int BATCH_SIZE = 64;

    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchBallotFreezeRepository freezes;
    private final MatchResultRepository results;
    private final DomainEventPublisher events;
    private final MatchViewsService views;
    private final TransactionRunner tx;
    private final Clock clock;

    @Override
    public void freezeDueBallots() {
        for (UUID matchId : freezes.due(clock.instant(), BATCH_SIZE)) {
            try {
                freeze(matchId);
            } catch (RuntimeException failure) {
                log.warn("Ballot freeze for match {} will retry ({})", matchId, failure.getClass().getSimpleName());
            }
        }
    }

    private void freeze(UUID matchId) {
        tx.run(() -> {
            MatchDataValue match = matches.lock(matchId);
            if (match == null || match.confirmedAt() == null || match.ballotFreezeAt() == null
                    || !match.confirmedAt().isBefore(match.ballotFreezeAt())
                    || clock.instant().isBefore(match.ballotFreezeAt())) {
                return null;
            }
            storeRoster(match);
            return null;
        });
    }

    private void storeRoster(MatchDataValue match) {
        UUID matchId = match.id();
        var roster = ballots.liveRosters(List.of(matchId)).getOrDefault(matchId, List.of()).stream()
                .filter(row -> row.fullName() != null).toList();
        var frozenAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean inserted = freezes.insert(matchId, frozenAt, roster);
        freezes.completeFreeze(matchId, frozenAt);
        if (inserted) {
            events.publish(new MatchBallotFrozen(match.teamId(), matchId, frozenAt));
        }
    }

    @Override
    public Optional<MatchBallotFreezeInfo> frozenRoster(UUID teamId, UUID matchId) {
        return freezes.frozenRoster(teamId, matchId)
                .map(f -> new MatchBallotFreezeInfo(f.matchId(), f.teamId(), f.cutoffAt(), f.frozenAt(), f.kickoffAt(),
                f.requiredTeamSize(), views.participants(f.roster())));
    }

    @Override
    public boolean lockProposalWindow(UUID teamId, UUID matchId) {
        var match = matches.lock(matchId);
        if (match == null || !match.teamId().equals(teamId)) {
            throw new BusinessException(ErrorCode.MATCH_NOT_FOUND);
        }
        return !freezes.proposalClosed(matchId) && results.findByMatch(matchId).isEmpty();
    }
}
