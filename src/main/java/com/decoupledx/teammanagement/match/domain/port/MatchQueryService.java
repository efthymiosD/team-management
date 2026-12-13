package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.util.List;
import java.util.UUID;

/**
 * Member-facing match reads (a teammates-only surface — the gate is inside,
 * ADR-0002): the team's matches closest kick-off first; before kick-off the
 * live opt-in state is the count, after kick-off the frozen participant
 * snapshot (D10/D-P13).
 */
public interface MatchQueryService {

    List<MatchInfo> list(UUID teamId);

    MatchInfo detail(UUID teamId, UUID matchId);
}
