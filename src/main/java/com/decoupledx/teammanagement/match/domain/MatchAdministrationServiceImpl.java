package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MatchAdministrationServiceImpl implements MatchAdministrationService {

    private final MatchPermissionsService permissions;
    private final MatchMutations mutations;
    private final MatchRepository matches;
    private final Clock clock;
    private final TransactionRunner tx;

    @Override
    public MatchInfo confirm(UUID teamId, UUID matchId) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        Instant now = clock.instant();
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            MatchMutations.requireBeforeKickOff(match, now);
            Match aggregate = Match.from(match);
            if (aggregate.getConfirmedAt() != null) {
                // DRV-4: idempotent — unchanged view, the source is never
                // overwritten (QUORUM stays QUORUM).
                return mutations.view(match, admin, now);
            }
            aggregate.confirm(MatchConfirmationSource.MANUAL, now);
            return mutations.view(matches.save(aggregate.toData()), admin, now);
        });
    }

    @Override
    public MatchInfo changeTeamSize(UUID teamId, UUID matchId, int requiredTeamSize) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        Instant now = clock.instant();
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            MatchMutations.requireBeforeKickOff(match, now);
            MatchTeamSize newSize = MatchTeamSize.of(requiredTeamSize);
            int optIns = mutations.optIns(matchId);
            if (optIns > newSize.players()) {
                // D11 lower bound: honest rejection, the state is untouched.
                throw new BusinessException(ErrorCode.MATCH_TEAM_SIZE_BELOW_OPTINS);
            }
            Match aggregate = Match.from(match);
            aggregate.changeTeamSize(requiredTeamSize);
            if (optIns >= newSize.players()) {
                // Rule 7 / DRV-7: confirmed iff optIns ≥ newSize — any window
                // state; an already-confirmed match keeps its columns.
                if (aggregate.getConfirmedAt() == null) {
                    aggregate.confirm(MatchConfirmationSource.QUORUM, now);
                }
            } else if (now.isBefore(match.votingClosesAt())
                    && aggregate.getConfirmedAt() != null) {
                // DRV-5: reopening only while the window is open; a past-close
                // frozen state is never undone (DRV-2).
                aggregate.deConfirm();
            }
            return mutations.view(matches.save(aggregate.toData()), admin, now);
        });
    }
}
