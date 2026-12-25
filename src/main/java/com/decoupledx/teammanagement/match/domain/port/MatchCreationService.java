package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.time.Instant;
import java.util.UUID;

/**
 * Announces a match for a team (team admins only — the gate is inside,
 * ADR-0002): voting opens immediately; voting closes at kick-off minus the
 * creator's duration preset (server-resolved). The kick-off must be
 * on the venue-zone slot grid inside the opening window and strictly in the
 * future.
 */
public interface MatchCreationService {

    MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            int requiredTeamSize, Integer durationMinutes);
}
