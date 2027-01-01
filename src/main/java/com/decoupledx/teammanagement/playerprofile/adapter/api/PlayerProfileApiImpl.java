package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import com.decoupledx.teammanagement.playerprofile.domain.port.DisplayPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.HistoricalProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.IssuedClaimDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerClaimService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileReadService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PreparedClaimDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.ProfileContactDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProjectionDataValue;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerProfileApiImpl implements PlayerProfileApi {

    private final PlayerProfileReadService profiles;
    private final PlayerProfileService profileService;
    private final PlayerProfilePhotoService photoService;
    private final PlayerClaimService claims;
    private final CareerStatsService career;
    private final PlayerRatingService ratings;
    private final DisplayPowerService displayPower;
    private final HistoricalProfileService historical;
    private final RatingCalculation calculation;

    @Override
    public PlayerProfileInfo currentProfile() {
        return view(profiles.currentProfile());
    }

    @Override
    public UUID currentProfileId() {
        return profiles.currentProfileId();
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
    public List<UUID> createHistoricalProfiles(List<String> names) {
        return historical.create(names);
    }

    @Override
    public List<PowerProfileInfo> powerProfiles(Collection<UUID> profileIds) {
        return displayPower.powerProfiles(profileIds).stream()
                .map(row -> new PowerProfileInfo(row.profileId(), row.power(), row.preferredPositions()))
                .toList();
    }

    @Override
    public List<RatingProfileInfo> ratingProfiles(Collection<UUID> profileIds) {
        return ratings.ratingProfiles(profileIds).stream().map(PlayerProfileApiImpl::ratingView).toList();
    }

    @Override
    public double scoringPower(double mean) {
        return displayPower.scoringPower(mean);
    }

    @Override
    public RatingEstimateInfo initialRating() {
        var estimate = calculation.initialEstimate();
        return new RatingEstimateInfo(estimate.mean(), estimate.variance());
    }

    @Override
    public Map<UUID, UUID> ratingAliases(Collection<UUID> profileIds) {
        return ratings.ratingAliases(profileIds);
    }

    @Override
    public RatingForecastInfo forecast(String modelVersion, List<RatingEstimateInfo> sideA,
            List<RatingEstimateInfo> sideB) {
        var forecast = calculation.forecastAtVersion(modelVersion, estimates(sideA), estimates(sideB));
        return new RatingForecastInfo(forecast.aWins(), forecast.draw(), forecast.bWins());
    }

    private static List<RatingEstimateDataValue> estimates(List<RatingEstimateInfo> side) {
        return side.stream().map(p -> new RatingEstimateDataValue(p.mean(), p.variance())).toList();
    }

    private static RatingProfileInfo ratingView(RatingProfileDataValue row) {
        RatingProjectionDataValue source = row.projection();
        RatingProjectionInfo projection = source == null ? null : new RatingProjectionInfo(source.ratedAppearances(),
                source.lastPlayedAt(), source.revision(), source.modelIdentifier(), source.parameterVersion());
        return new RatingProfileInfo(row.profileId(), row.estimate().mean(), row.estimate().variance(),
                row.preferredPositions(), projection);
    }

    @Override
    public PlayerProfileInfo applyMyPhoto(String photoPath) {
        return view(photoService.applyMyPhoto(photoPath));
    }

    @Override
    public PlayerProfileInfo applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions) {
        return view(profileService.applyMyProfile(fullName, phone, birthDate, nationality, preferredPositions));
    }

    @Override
    public PlayerProfileInfo registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions) {
        return issuedView(claims.registerUnclaimedProfile(fullName, phone, birthDate, nationality, preferredPositions));
    }

    @Override
    public UUID profileIdForAccount(UUID accountId) {
        return profiles.profileIdForAccount(accountId);
    }

    @Override
    public PlayerProfileInfo profile(UUID profileId) {
        return view(profiles.profile(profileId));
    }

    @Override
    public List<PlayerProfileInfo> profilesByIds(Collection<UUID> profileIds) {
        return profiles.profilesByIds(profileIds).stream().map(PlayerProfileApiImpl::view).toList();
    }

    @Override
    public Map<String, PlayerProfileInfo> profilesByPhones(Collection<String> phones) {
        Map<String, PlayerProfileInfo> byPhone = new LinkedHashMap<>();
        for (ProfileContactDataValue contact : profiles.profilesByPhones(phones)) {
            byPhone.put(contact.profile().phone(), view(contact));
        }
        return byPhone;
    }

    @Override
    public boolean isPending(UUID profileId) {
        return profiles.isPending(profileId);
    }

    @Override
    public void deleteUnclaimedProfile(UUID profileId) {
        claims.deleteUnclaimedProfile(profileId);
    }

    @Override
    public PlayerProfileInfo regenerateClaimToken(UUID profileId) {
        return issuedView(claims.regenerateClaimToken(profileId));
    }

    @Override
    public PlayerProfileInfo profileByClaimToken(String rawToken) {
        return view(claims.profileByClaimToken(rawToken));
    }

    @Override
    public PreparedClaimInfo prepareClaim(String rawToken) {
        PreparedClaimDataValue claim = claims.prepareClaim(rawToken);
        return new PreparedClaimInfo(claim.pendingProfileId(), claim.accountId());
    }

    @Override
    public PlayerProfileInfo redeemClaim(PreparedClaimInfo claim, String rawToken) {
        return view(claims.redeemClaim(new PreparedClaimDataValue(claim.pendingProfileId(), claim.accountId()), rawToken));
    }

    @Override
    public void lockClaimIdentityChanges() {
        claims.lockClaimIdentityChanges();
    }

    private static PlayerProfileInfo view(ProfileContactDataValue contact) {
        return contact == null ? null : view(contact.profile(), contact.email(), null);
    }

    private static PlayerProfileInfo issuedView(IssuedClaimDataValue issued) {
        return view(issued.profile(), null, issued.rawToken());
    }

    private static PlayerProfileInfo view(PlayerProfileDataValue profile, String email, String rawClaimToken) {
        return new PlayerProfileInfo(profile.id(), profile.accountId(), profile.fullName(),
                email, profile.phone(), formatBirthDate(profile.birthDate()),
                profile.nationality(), profile.preferredPositions(), profile.photoPath(),
                rawClaimToken);
    }

    private static String formatBirthDate(LocalDate birthDate) {
        return birthDate == null ? null : birthDate.toString();
    }
}
