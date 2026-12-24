package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.tokens.OneTimeTokens;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;

@RequiredArgsConstructor
class PlayerProfileServiceImpl implements PlayerProfileService {

    private final CurrentPlayerProfile currentPlayer;
    private final PlayerProfileRepository profiles;
    private final Clock clock;

    @Override
    public boolean myProfileIsComplete() {
        return PlayerProfile.from(currentPlayer.current()).isComplete();
    }

    @Override
    public PlayerProfileDataValue registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality, List<PreferredPosition> preferredPositions,
            String rawClaimToken) {
        PlayerProfile profile = PlayerProfile.unclaimed(fullName, phone, birthDate, nationality,
                preferredPositions, OneTimeTokens.hash(rawClaimToken), clock.instant());
        return profiles.save(profile.toData());
    }

    @Override
    public PlayerProfileDataValue linkAccount(UUID profileId, UUID accountId) {
        PlayerProfileDataValue claimable = profiles.find(profileId);
        if (claimable == null) {
            throw new BusinessException(ErrorCode.CLAIM_TOKEN_UNKNOWN);
        }
        PlayerProfile claimed = PlayerProfile.from(claimable);
        claimed.linkAccount(accountId, clock.instant());
        claimed.clearClaimTokenHash(clock.instant());
        try {
            return profiles.save(claimed.toData());
        } catch (ConcurrencyFailureException versionRace) {
            // The guarded consume already made this branch single-entry; a
            // CFE here is an unrelated lock race — fail CLOSED with the
            // honest already-claimed conflict (aborted-tx rule: no SQL in
            // the catch; the loss mode maps by exception type).
            throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
        } catch (DataIntegrityViolationException accountUniqueRace) {
            // account-unique DIVE from the UPDATE: THIS account got another
            // profile concurrently (provision/claim race) → the conflict.
            throw new BusinessException(ErrorCode.ACCOUNT_ALREADY_PROFILED);
        }
    }

    @Override
    public PlayerProfileDataValue regenerateClaimToken(UUID profileId, String claimTokenHash) {
        PlayerProfile refreshed = PlayerProfile.from(profiles.find(profileId));
        refreshed.setClaimTokenHash(claimTokenHash);
        return profiles.save(refreshed.toData());
    }

    @Override
    public PlayerProfileDataValue applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions) {
        PlayerProfileDataValue profile = currentPlayer.current();
        PlayerProfile changed = PlayerProfile.from(profile);
        changed.updateDetails(fullName, phone, birthDate, nationality, preferredPositions,
                clock.instant());
        return profiles.save(changed.toData());
    }
}
