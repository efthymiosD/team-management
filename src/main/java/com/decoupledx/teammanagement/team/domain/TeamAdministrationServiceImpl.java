package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.UnresolvedMatchGuard;
import com.decoupledx.teammanagement.team.domain.port.TeamAdministrationService;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class TeamAdministrationServiceImpl implements TeamAdministrationService {

    private final TeamPermissionsService permissions;
    private final PlayerProfileApi players;
    private final TeamMembershipRepository memberships;
    private final UnresolvedMatchGuard unresolvedMatches;
    private final TeamViewsService views;
    private final TransactionRunner tx;

    @Override
    public TeamMemberInfo promote(UUID teamId, UUID profileId) {
        return tx.run(() -> {
            permissions.requireAdmin(teamId);
            TeamMembershipDataValue membership = membership(teamId, profileId);
            // A PENDING member (no linked account) cannot be promoted —
            // they claim first, then become eligible.
            if (players.isPending(profileId)) {
                throw new BusinessException(ErrorCode.MEMBER_PENDING);
            }
            if (TeamMembershipRole.PLAYER.name().equals(membership.role())) {
                TeamMembership changed = TeamMembership.from(membership);
                changed.promote();
                membership = memberships.save(changed.toData());
            }
            return views.memberInfo(membership, players.profile(profileId),
                    permissions.viewerProfileIdOrNull(), true);
        });
    }

    @Override
    public TeamMemberInfo demote(UUID teamId, UUID profileId) {
        return tx.run(() -> {
            permissions.requireAdmin(teamId);
            TeamMembershipDataValue membership = membership(teamId, profileId);
            if (TeamMembershipRole.ADMIN.name().equals(membership.role()) && memberships.lockAdmins(teamId).size() <= 1) {
                // concurrent last-admin race: the loser re-reads the shrunken
                throw new BusinessException(ErrorCode.LAST_ADMIN);
            }
            TeamMembership changed = TeamMembership.from(membership);
            changed.demote();
            TeamMembershipDataValue saved = memberships.save(changed.toData());
            return views.memberInfo(saved, players.profile(profileId),
                    permissions.viewerProfileIdOrNull(), true);
        });
    }

    @Override
    public void removeMember(UUID teamId, UUID profileId) {
        tx.run(() -> {
            UUID actor = permissions.viewerProfileIdOrNull();
            permissions.requireAdmin(teamId, actor);
            TeamMembershipDataValue membership = membership(teamId, profileId);
            if (TeamMembershipRole.ADMIN.name().equals(membership.role()) && memberships.lockAdmins(teamId).size() <= 1) {
                throw new BusinessException(ErrorCode.LAST_ADMIN);
            }
            // REQ-23: a member leaves no dangling match state — removals are
            // blocked while the team still owns an unresolved match.
            if (unresolvedMatches.hasUnresolved(teamId)) {
                throw new BusinessException(ErrorCode.MEMBER_REMOVAL_BLOCKED);
            }
            // Claims lock identity before touching profiles and memberships; removal follows the same order.
            players.lockClaimIdentityChanges();
            memberships.delete(membership);
            // A removed member with no memberships left and a still-unclaimed
            // profile is hard-deleted.
            if (memberships.findByProfile(profileId).isEmpty() && players.isPending(profileId)) {
                players.deleteUnclaimedProfile(profileId);
            }
            return null;
        });
    }

    private TeamMembershipDataValue membership(UUID teamId, UUID profileId) {
        TeamMembershipDataValue membership = memberships.find(teamId, profileId);
        if (membership == null) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        return membership;
    }
}
