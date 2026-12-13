package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.time.Instant;
import java.util.UUID;

/**
 * Announces a match for a team (team admins only — the gate is inside,
 * ADR-0002): voting opens immediately and closes at the admin's override
 * (≤ start) or at the match start (D12 default).
 */
public interface MatchCreationService {

    MatchInfo create(UUID teamId, Instant startsAt, Instant closesAt, String label,
            int requiredTeamSize);
}
