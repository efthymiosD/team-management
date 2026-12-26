package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.tokens.OneTimeTokens;
import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi;
import com.decoupledx.teammanagement.identity.adapter.api.AccountId;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;

@RequiredArgsConstructor
class PlayerProfileApiImpl implements PlayerProfileApi {

    private final CurrentPlayerProfile currentPlayer;
    private final PlayerProfileService profileService;
    private final PlayerProfilePhotoService photoService;
    private final PlayerProfileRepository profiles;
    private final AccountDirectoryApi directory;
    private final CareerStatsService career;
    private final PlayerPowerService powers;

    @Override
    public PlayerProfileInfo currentProfile() {
        return view(currentPlayer.current(), null);
    }

    @Override
    public UUID currentProfileId() {
        return currentPlayer.current().id();
    }

    @Override
    public boolean myProfileIsComplete() {
        return profileService.myProfileIsComplete();
    }

    @Override
    public List<CareerStatsInfo> careerStats(UUID teamId, Collection<UUID> profileIds) {
        return career.careerStats(teamId, profileIds).stream()
                .map(row -> new CareerStatsInfo(row.profileId(), row.fullName(), row.games(),
                        row.wins(), row.draws(), row.losses(), row.points()))
                .toList();
    }

    @Override
    public void replaceTeamCareer(UUID teamId, List<CareerStatsInfo> totals) {
        career.replaceTeamCareer(teamId, totals.stream().map(row -> new CareerStatsDataValue(
                row.profileId(), row.fullName(), row.games(), row.wins(), row.draws(),
                row.losses(), row.points())).toList());
    }

    @Override
    public List<PowerProfileInfo> powerProfiles(Collection<UUID> profileIds) {
        return powers.powerProfiles(profileIds).stream()
                .map(row -> new PowerProfileInfo(row.profileId(), row.power(), row.preferredPositions()))
                .toList();
    }

    @Override
    public PlayerProfileInfo applyMyPhoto(String photoPath) {
        return view(photoService.applyMyPhoto(photoPath), null);
    }

    @Override
    public PlayerProfileInfo applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions) {
        return view(profileService.applyMyProfile(fullName, phone, birthDate, nationality,
                preferredPositions), null);
    }

    @Override
    public PlayerProfileInfo registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions) {
        String rawToken = OneTimeTokens.generate();
        return view(profileService.registerUnclaimedProfile(fullName, phone, birthDate,
                nationality, preferredPositions, rawToken), rawToken);
    }

    @Override
    public UUID profileIdForAccount(UUID accountId) {
        PlayerProfileDataValue profile = profiles.findByAccount(accountId);
        return profile != null ? profile.id() : null;
    }

    @Override
    public PlayerProfileInfo profile(UUID profileId) {
        PlayerProfileDataValue profile = profiles.find(profileId);
        return profile != null ? view(profile, null) : null;
    }

    @Override
    public List<PlayerProfileInfo> profilesByIds(Collection<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return List.of();
        }
        List<PlayerProfileDataValue> found = profiles.findAllByIds(profileIds);
        Map<UUID, String> emails = emailsOf(found);
        return found.stream().map(profile -> view(profile, emails, null)).toList();
    }

    @Override
    public boolean isPending(UUID profileId) {
        PlayerProfileDataValue profile = profiles.find(profileId);
        return profile != null && profile.accountId() == null;
    }

    @Override
    public void deleteUnclaimedProfile(UUID profileId) {
        profiles.deleteById(profileId);
    }

    @Override
    public PlayerProfileInfo regenerateClaimToken(UUID profileId) {
        String rawToken = OneTimeTokens.generate();
        try {
            return view(profileService.regenerateClaimToken(profileId,
                    OneTimeTokens.hash(rawToken)), rawToken);
        } catch (ConcurrencyFailureException claimRace) {
            // The pending member CLAIMED the profile mid-flight (the
            // optimistic version consumed their window) — the honest
            // already-claimed conflict.
            throw new BusinessException(ErrorCode.PROFILE_ALREADY_CLAIMED);
        }
    }

    @Override
    public PlayerProfileInfo profileByClaimToken(String rawToken) {
        return view(profileService.claimableProfile(rawToken), null);
    }

    @Override
    public PreparedClaimInfo prepareClaim(String rawToken) {
        UUID accountId = profileService.claimingAccountId();
        return new PreparedClaimInfo(profileService.claimableProfile(rawToken).id(), accountId);
    }

    @Override
    public PlayerProfileInfo redeemClaim(PreparedClaimInfo claim, String rawToken) {
        return view(profileService.redeemClaim(claim.pendingProfileId(), claim.accountId(), rawToken), null);
    }

    private Map<UUID, String> emailsOf(List<PlayerProfileDataValue> profiles) {
        List<AccountId> accountIds = profiles.stream()
                .filter(profile -> profile.accountId() != null)
                .map(profile -> AccountId.of(profile.accountId().toString()))
                .toList();
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        return directory.emails(accountIds);
    }

    private PlayerProfileInfo view(PlayerProfileDataValue profile, String rawClaimToken) {
        return view(profile, null, rawClaimToken);
    }

    private PlayerProfileInfo view(PlayerProfileDataValue profile, Map<UUID, String> emails,
            String rawClaimToken) {
        String email = emailOf(profile, emails);
        return new PlayerProfileInfo(profile.id(), profile.accountId(), profile.fullName(),
                email, profile.phone(), formatBirthDate(profile.birthDate()),
                profile.nationality(), profile.preferredPositions(), profile.photoPath(),
                rawClaimToken);
    }

    private String emailOf(PlayerProfileDataValue profile, Map<UUID, String> emails) {
        if (profile.accountId() == null) {
            return null;
        }
        if (emails != null && emails.containsKey(profile.accountId())) {
            return emails.get(profile.accountId());
        }
        return directory.emails(List.of(AccountId.of(profile.accountId().toString())))
                .get(profile.accountId());
    }

    private static String formatBirthDate(LocalDate birthDate) {
        return birthDate == null ? null : birthDate.toString();
    }
}
