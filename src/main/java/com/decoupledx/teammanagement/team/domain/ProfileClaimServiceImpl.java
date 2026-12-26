package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreparedClaimInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.ClaimPreviewInfo;
import com.decoupledx.teammanagement.team.domain.port.ProfileClaimService;
import com.decoupledx.teammanagement.team.domain.port.TeamDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProfileClaimServiceImpl implements ProfileClaimService {

    private final PlayerProfileApi players;
    private final TeamMembershipRepository memberships;
    private final TeamRepository teams;
    private final TeamPermissionsService permissions;
    private final TransactionRunner tx;

    @Override
    public ClaimPreviewInfo preview(String claimToken) {
        PlayerProfileInfo claimable = players.profileByClaimToken(claimToken);
        // A pending member belongs to exactly one team (their only membership).
        TeamMembershipDataValue membership = memberships.findByProfile(claimable.profileId())
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN));
        TeamDataValue team = teams.find(membership.teamId());
        if (team == null) {
            throw new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN);
        }
        return new ClaimPreviewInfo(claimable.profileId(), team.id(), team.name(),
                team.logoPath(), claimable.fullName(), claimable.phone());
    }

    @Override
    public PlayerProfileInfo regenerateClaimLink(UUID teamId, UUID profileId) {
        UUID adminProfileId = permissions.viewerProfileIdOrNull();
        return tx.run(() -> {
            permissions.requireAdmin(teamId, adminProfileId);
            if (memberships.find(teamId, profileId) == null) {
                throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
            }
            return players.regenerateClaimToken(profileId);
        });
    }

    @Override
    public PlayerProfileInfo claim(String claimToken) {
        PreparedClaimInfo claim = players.prepareClaim(claimToken);
        return tx.run(() -> {
            PlayerProfileInfo claimed = players.redeemClaim(claim, claimToken);
            if (!claim.pendingProfileId().equals(claimed.profileId())) {
                repointMemberships(claim.pendingProfileId(), claimed.profileId());
                players.deleteUnclaimedProfile(claim.pendingProfileId());
            }
            return claimed;
        });
    }

    /// The existing-account merge: every team the PENDING placeholder joined
    /// moves to the player's existing profile (duplicate memberships for a
    /// team the player is already in are simply discarded). One unit with
    /// the caller's transaction — the re-points and the placeholder removal
    /// (in the caller) commit or roll back together (aborted-tx rule).
    private void repointMemberships(UUID fromProfileId, UUID toProfileId) {
        for (TeamMembershipDataValue pending : memberships.findByProfile(fromProfileId)) {
            if (memberships.find(pending.teamId(), toProfileId) != null) {
                memberships.delete(pending);
            } else {
                memberships.save(TeamMembership
                        .create(pending.teamId(), toProfileId,
                                TeamMembershipRole.PLAYER, pending.joinedAt())
                        .toData());
                memberships.delete(pending);
            }
        }
    }
}
