package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.tokens.OneTimeTokens;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingIdentityChanged;
import com.decoupledx.teammanagement.playerprofile.domain.port.IssuedClaimDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerClaimService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PreparedClaimDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.ProfileContactDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingIdentityRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerClaimServiceImpl implements PlayerClaimService {

    private final PlayerProfileRepository profiles;
    private final Clock clock;
    private final CurrentAccountApi accounts;
    private final ProfileContactsService contacts;
    private final RatingIdentityRepository identities;
    private final DomainEventPublisher events;

    @Override
    public IssuedClaimDataValue registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality, List<PreferredPosition> preferredPositions) {
        String rawToken = OneTimeTokens.generate();
        PlayerProfile profile = PlayerProfile.unclaimed(fullName, phone, birthDate, nationality,
                preferredPositions, OneTimeTokens.hash(rawToken), clock.instant());
        return new IssuedClaimDataValue(profiles.save(profile.toData()), rawToken);
    }

    @Override
    public IssuedClaimDataValue regenerateClaimToken(UUID profileId) {
        PlayerProfileDataValue pending = profiles.find(profileId);
        if (pending == null || pending.accountId() != null) {
            throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
        }
        String rawToken = OneTimeTokens.generate();
        PlayerProfile refreshed = PlayerProfile.from(pending);
        refreshed.setClaimTokenHash(OneTimeTokens.hash(rawToken));
        return new IssuedClaimDataValue(profiles.saveRegeneratedClaim(refreshed.toData()), rawToken);
    }

    @Override
    public ProfileContactDataValue profileByClaimToken(String rawToken) {
        return contacts.enrich(claimableProfile(rawToken));
    }

    @Override
    public PreparedClaimDataValue prepareClaim(String rawToken) {
        UUID accountId = UUID.fromString(accounts.currentAccountId().value());
        return new PreparedClaimDataValue(claimableProfile(rawToken).id(), accountId);
    }

    @Override
    public void lockClaimIdentityChanges() {
        identities.lockRevision();
    }

    @Override
    public ProfileContactDataValue redeemClaim(PreparedClaimDataValue claim, String rawToken) {
        lockClaimIdentityChanges();
        if (!profiles.consumeClaimToken(claim.pendingProfileId(), OneTimeTokens.hash(rawToken))) {
            throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
        }
        PlayerProfileDataValue existing = profiles.findByAccount(claim.accountId());
        if (existing == null) {
            return contacts.enrich(linkAccount(claim.pendingProfileId(), claim.accountId()));
        }
        // Only a pending profile can be the source; only an account-linked profile can be the target.
        // A claimed profile never becomes pending again, so aliases are single-hop and cannot cycle.
        identities.addAlias(claim.pendingProfileId(), existing.id());
        events.publish(new RatingIdentityChanged(claim.accountId(), clock.instant()));
        return contacts.enrich(existing);
    }

    @Override
    public void deleteUnclaimedProfile(UUID profileId) {
        profiles.deleteById(profileId);
    }

    private PlayerProfileDataValue claimableProfile(String rawToken) {
        PlayerProfileDataValue pending = profiles.findByClaimTokenHash(OneTimeTokens.hash(rawToken));
        if (pending == null) {
            throw new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN);
        }
        if (pending.accountId() != null) {
            throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
        }
        return pending;
    }

    private PlayerProfileDataValue linkAccount(UUID profileId, UUID accountId) {
        PlayerProfileDataValue claimable = profiles.find(profileId);
        if (claimable == null) {
            throw new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN);
        }
        PlayerProfile claimed = PlayerProfile.from(claimable);
        claimed.linkAccount(accountId, clock.instant());
        claimed.clearClaimTokenHash(clock.instant());
        return profiles.saveClaimedProfile(claimed.toData());
    }
}
