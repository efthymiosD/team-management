package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MatchCreationServiceImpl implements MatchCreationService {

    private final MatchPermissionsService permissions;
    private final MatchRepository matches;
    private final MatchViewsService views;
    private final Clock clock;
    private final TransactionRunner tx;

    @Override
    public MatchInfo create(UUID teamId, Instant startsAt, Instant closesAt, String label,
            int requiredTeamSize) {
        // The team gate is cheap reads (the team module's own view); the write
        // is ONE tx, clock reads stay outside the tx boundary.
        UUID createdBy = permissions.requireMatchAdmin(teamId);
        Instant now = clock.instant();
        return tx.run(() -> {
            Match match = Match.create(teamId, startsAt, closesAt, label, requiredTeamSize,
                    createdBy, now);
            MatchDataValue saved = matches.save(match.toData());
            return views.created(saved, now);
        });
    }
}
