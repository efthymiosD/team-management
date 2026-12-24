package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.ClaimPreviewInfo;
import com.decoupledx.teammanagement.team.domain.port.ProfileClaimService;
import com.decoupledx.teammanagement.team.domain.port.TeamDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * Claim ORCHESTRATION (stays team-side until the claim flow re-homes to
 * playerprofile): the profile-side operations (token lookup, guarded
 * consume, account link, merge cleanup) run through the playerprofile edge;
 * the membership facts and the re-pointing are this module's own state.
 */
@RequiredArgsConstructor
class ProfileClaimServiceImpl implements ProfileClaimService {

    private final CurrentAccountApi accounts;
    private final PlayerProfileApi players;
    private final TeamMembershipRepository memberships;
    private final TeamRepository teams;
    private final TeamPermissionsService permissions;
    private final TransactionRunner tx;

    @Override
    public ClaimPreviewInfo preview(String claimToken) {
        PlayerProfileInfo claimable = players.profileByClaimToken(claimToken);
        if (claimable == null || claimable.accountId() != null) {
            throw new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN);
        }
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
        return tx.run(() -> {
            permissions.requireAdmin(teamId);
            if (memberships.find(teamId, profileId) == null) {
                throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
            }
            PlayerProfileInfo pending = players.profile(profileId);
            if (pending == null || pending.accountId() != null) {
                // Claimed profiles have no pending link to regenerate.
                throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
            }
            return players.regenerateClaimToken(profileId);
        });
    }

    @Override
    public PlayerProfileInfo claim(String claimToken) {
        // Resolution (no provisioning!) happens here so that a claim NEVER
        // ends up linking/creating a second profile for the same account.
        UUID accountId = UUID.fromString(accounts.currentAccountId().value());
        PlayerProfileInfo claimable = players.profileByClaimToken(claimToken);
        if (claimable == null) {
            throw new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN);
        }
        if (claimable.accountId() != null) {
            throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
        }
        PlayerProfileInfo existing = players.profileByAccount(accountId);
        return tx.run(() -> {
            // THE guarded single-use consume: exactly one parallel caller
            // wins; the loser surfaces the honest already-claimed conflict.
            if (!players.consumeClaimToken(claimable.profileId(), claimToken)) {
                throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
            }
            if (existing != null) {
                // Claim of a pending member by an account that ALREADY has
                // a profile: the player's own profile wins — memberships
                // re-point, placeholder deleted.
                repointMemberships(claimable.profileId(), existing.profileId());
                players.deleteUnclaimedProfile(claimable.profileId());
                return existing;
            }
            return players.linkAccount(claimable.profileId(), accountId);
        });
    }

    /**
     * The existing-account merge: every team the PENDING placeholder joined
     * moves to the player's existing profile (duplicate memberships for a
     * team the player is already in are simply discarded). One unit with
     * the caller's transaction — the re-points and the placeholder removal
     * (in the caller) commit or roll back together (aborted-tx rule).
     */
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
