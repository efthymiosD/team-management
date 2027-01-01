package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// Facade over the playerprofile module's use-case and query ports — the
/// bean other modules use for this module. Self-service mutations are
/// "me"-scoped inside the domain (ADR-0002); Team orchestrates membership
/// changes when registering or claiming a profile.
public interface PlayerProfileApi {

    /// The acting account's player profile, PROVISIONED on first use (the
    /// me-seam runs outside any wrapped transaction by agreement).
    PlayerProfileInfo currentProfile();

    /// Cheap me-resolution for authorization edges (no view building).
    UUID currentProfileId();

    /// Whether the acting account's required info is saved (gate input).
    boolean myProfileIsComplete();

    /// Batched career totals for the requested profiles in this team; absent rows are omitted.
    List<CareerStatsInfo> careerStats(UUID teamId, Collection<UUID> profileIds);

    /// Replaces the complete career projection for this team, removing omitted rows.
    void replaceTeamCareer(UUID teamId, List<CareerStatsInfo> totals);

    /// Creates historical profiles in input order without accounts, contacts or claim tokens.
    List<UUID> createHistoricalProfiles(List<String> names);

    /// Internal batch read of derived display power and ordered positions.
    /// The display score is not a stored rating, an estimator input or a side-selection input.
    /// Unknown profiles are omitted; unrated profiles resolve to the configured default without a write.
    List<PowerProfileInfo> powerProfiles(Collection<UUID> profileIds);

    /// Full-precision internal batch read of the served person-wide estimates and ordered positions.
    /// Unknown profiles are omitted; an initial estimate has no projection metadata and creates no row.
    List<RatingProfileInfo> ratingProfiles(Collection<UUID> profileIds);

    /// Full precision 0–100 power for the reference objective, derived from a pinned estimate.
    double scoringPower(double mean);

    /// Initial estimate when a frozen historical roster identity no longer has a profile.
    RatingEstimateInfo initialRating();

    /// Internal canonical identities for retired profile IDs; use under the rating identity guard.
    Map<UUID, UUID> ratingAliases(Collection<UUID> profileIds);

    /// Internal read-only forecast using estimates and model parameters captured at generation time.
    RatingForecastInfo forecast(String modelVersion, List<RatingEstimateInfo> sideA, List<RatingEstimateInfo> sideB);

    /// Replaces the acting account's own profile photo (web path under /uploads).
    PlayerProfileInfo applyMyPhoto(String photoPath);

    /// Self-service edit of the acting account's full profile: phone is
    /// required + validated, birthday optional, nationality an ISO alpha-2
    /// code, the preferred position required.
    PlayerProfileInfo applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions);

    /// Creates an UNCLAIMED profile for the team module's member
    /// registration: the raw claim token appears exactly once, in the
    /// returned info (ADR-0003).
    PlayerProfileInfo registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions);

    /// The profile id linked to the account, or null when none is linked.
    UUID profileIdForAccount(UUID accountId);

    /// One profile brief, or null for an unknown id.
    PlayerProfileInfo profile(UUID profileId);

    /// Batched profile briefs (at most one batched e-mail lookup) — the
    /// team roster views' read edge; unknown ids are absent from the result.
    List<PlayerProfileInfo> profilesByIds(Collection<UUID> profileIds);

    /// Batched duplicate detection for the import (FEAT-003 REQ-13): the
    /// keys are CANONICAL phone values, the values the profile briefs
    /// (profileId + fullName + accountId for the claimed flag). Missing
    /// phones are absent from the map.
    Map<String, PlayerProfileInfo> profilesByPhones(Collection<String> phones);

    /// True when the profile has NO linked account (a pending member).
    boolean isPending(UUID profileId);

    /// Hard-deletes an UNCLAIMED profile (pending-member removal).
    void deleteUnclaimedProfile(UUID profileId);

    /// Mints a FRESH claim token for a pending profile — replacing the
    /// previous one (one active link). The RAW token rides the returned
    /// info once (ADR-0003).
    PlayerProfileInfo regenerateClaimToken(UUID profileId);

    /// The unclaimed profile a claim token currently points at, or throws for an invalid token.
    PlayerProfileInfo profileByClaimToken(String rawToken);

    /// Resolves the acting account and pending profile before Team starts the claim transaction.
    PreparedClaimInfo prepareClaim(String rawToken);

    /// Consumes the token inside Team's claim transaction. Returns the linked
    /// profile, or the claimant's pre-existing profile when Team must merge memberships.
    PlayerProfileInfo redeemClaim(PreparedClaimInfo claim, String rawToken);

    /// Locks identity changes in the caller's transaction before removing membership/profile state.
    void lockClaimIdentityChanges();
}
