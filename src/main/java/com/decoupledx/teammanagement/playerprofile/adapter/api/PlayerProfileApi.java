package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Facade over the playerprofile module's use-case and query ports — the
 * bean other modules use for this module. Self-service mutations are
 * "me"-scoped INSIDE the domain (ADR-0002); the claim edges are consumed by
 * the team module's registration/claim orchestration until that flow re-homes
 * here; the roster reads are the batched briefs the team views use.
 */
public interface PlayerProfileApi {

    /**
     * The acting account's player profile, PROVISIONED on first use (the
     * me-seam runs outside any wrapped transaction by agreement).
     */
    PlayerProfileInfo currentProfile();

    /** Cheap me-resolution for authorization edges (no view building). */
    UUID currentProfileId();

    /** Whether the acting account's required info is saved (gate input). */
    boolean myProfileIsComplete();

    /** Replaces the acting account's own profile photo (web path under /uploads). */
    PlayerProfileInfo applyMyPhoto(String photoPath);

    /**
     * Self-service edit of the acting account's full profile: phone is
     * required + validated, birthday optional, nationality an ISO alpha-2
     * code, the preferred position required.
     */
    PlayerProfileInfo applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions);

    /**
     * Creates an UNCLAIMED profile for the team module's member
     * registration: the raw claim token appears exactly once, in the
     * returned info (ADR-0003).
     */
    PlayerProfileInfo registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions);

    /** The profile id linked to the account, or null when none is linked. */
    UUID profileIdForAccount(UUID accountId);

    /** One profile brief, or null for an unknown id. */
    PlayerProfileInfo profile(UUID profileId);

    /**
     * Batched profile briefs (ONE query + ONE batched e-mail lookup) — the
     * team roster views' read edge; unknown ids are absent from the result.
     */
    List<PlayerProfileInfo> profilesByIds(Collection<UUID> profileIds);

    /** True when the profile has NO linked account (a pending member). */
    boolean isPending(UUID profileId);

    /** Hard-deletes an UNCLAIMED profile (pending-member removal). */
    void deleteUnclaimedProfile(UUID profileId);

    /**
     * Mints a FRESH claim token for a pending profile — replacing the
     * previous one (one active link). The RAW token rides the returned
     * info once (ADR-0003).
     */
    PlayerProfileInfo regenerateClaimToken(UUID profileId);

    /** The unclaimed profile a claim token currently points at, or null. */
    PlayerProfileInfo profileByClaimToken(String rawToken);

    /** The profile linked to the account, or null. */
    PlayerProfileInfo profileByAccount(UUID accountId);

    /**
     * THE guarded single-use consume: exactly one parallel claimant wins;
     * the raw token is hashed at this boundary (storage stays hash-only).
     */
    boolean consumeClaimToken(UUID profileId, String rawToken);

    /**
     * Links an account to an unclaimed profile and clears the claim token:
     * races surface as the honest business conflicts (already-claimed /
     * account-already-profiled) translated inside this module.
     */
    PlayerProfileInfo linkAccount(UUID profileId, UUID accountId);
}
