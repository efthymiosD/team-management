package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/// The team module's acting-viewer gate, resolved through the identity +
/// playerprofile edges: an account with no linked profile is
/// NOT\_TEAM\_MEMBER (no provisioning side effect on a gated read); the admin
/// state is domain fact (never a JWT role).
@RequiredArgsConstructor
class TeamPermissionsService {

    private final CurrentAccountApi accounts;
    private final PlayerProfileApi players;
    private final TeamMembershipRepository memberships;

    UUID requireMember(UUID teamId) {
        UUID viewer = viewerProfileIdOrNull();
        TeamMembershipDataValue mine = memberships.find(teamId, viewer);
        if (mine == null) {
            throw new BusinessException(ErrorCode.NOT_TEAM_MEMBER);
        }
        return viewer;
    }

    void requireAdmin(UUID teamId) {
        UUID viewer = viewerProfileIdOrNull();
        requireAdmin(teamId, viewer);
    }

    void requireAdmin(UUID teamId, UUID actorProfileId) {
        TeamMembershipDataValue mine = memberships.find(teamId, actorProfileId);
        if (mine == null) {
            throw new BusinessException(ErrorCode.NOT_TEAM_MEMBER);
        }
        if (!TeamMembershipRole.ADMIN.name().equals(mine.role())) {
            throw new BusinessException(ErrorCode.NOT_TEAM_ADMIN);
        }
    }

    UUID viewerProfileIdOrNull() {
        return players.profileIdForAccount(accountId());
    }

    private UUID accountId() {
        return UUID.fromString(accounts.currentAccountId().value());
    }
}
