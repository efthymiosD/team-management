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
    private final KickOffSlotRules kickOffSlots;

    @Override
    public MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            int requiredTeamSize) {
        // The team gate is cheap reads (the team module's own view); the write
        // is ONE tx, clock reads stay outside the tx boundary.
        UUID createdBy = permissions.requireMatchAdmin(teamId);
        // REQ-20: the preset is resolved SERVER-SIDE (the audit of the choice);
        // an unknown value is a request-validation failure (BV-042).
        MatchClosePreset preset = MatchClosePreset.from(closesPreset);
        Instant now = clock.instant();
        // D17 (authoritative for REST and webui alike): the venue-zone wall
        // clock decides grid + window — before any write.
        kickOffSlots.validateInstant(startsAt);
        return tx.run(() -> {
            Match match = Match.create(teamId, startsAt, preset, label, requiredTeamSize,
                    createdBy, now);
            MatchDataValue saved = matches.save(match.toData());
            return views.created(saved, now);
        });
    }
}
