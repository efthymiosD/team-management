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
    private final MatchDurationRules durationRules;

    @Override
    public MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            int requiredTeamSize, Integer durationMinutes) {
        // The team gate is cheap reads (the team module's own view); the write
        // is ONE tx, clock reads stay outside the tx boundary.
        UUID createdBy = permissions.requireMatchAdmin(teamId);
        // The preset is resolved SERVER-SIDE (the audit of the choice);
        // an unknown value is a request-validation failure.
        MatchClosePreset preset = MatchClosePreset.from(closesPreset);
        Instant now = clock.instant();
        // The venue-zone wall clock (authoritative for REST and webui
        // alike) decides grid + window — before any write.
        kickOffSlots.validateInstant(startsAt);
        Integer duration = durationRules.validate(durationMinutes);
        return tx.run(() -> {
            Match match = Match.create(teamId, startsAt, preset, label, requiredTeamSize,
                    duration, createdBy, now);
            MatchDataValue saved = matches.save(match.toData());
            return views.created(saved, now);
        });
    }
}
