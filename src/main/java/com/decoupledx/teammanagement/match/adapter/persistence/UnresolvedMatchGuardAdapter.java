package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.team.adapter.api.UnresolvedMatchGuard;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/// The team module's outbound [UnresolvedMatchGuard] answered over the match
/// module's own repository read — the dependency direction stays match →
/// team, so no Modulith cycle forms. Pure delegation, no business logic.
@Component
@RequiredArgsConstructor
class UnresolvedMatchGuardAdapter implements UnresolvedMatchGuard {

    private final MatchRepository matches;

    @Override
    public boolean hasUnresolved(UUID teamId) {
        return matches.hasUnresolved(teamId);
    }
}
