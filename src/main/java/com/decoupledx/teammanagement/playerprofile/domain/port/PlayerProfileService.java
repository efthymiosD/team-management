package com.decoupledx.teammanagement.playerprofile.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The acting account manages ITS OWN player profile — the full self-service
 * field set (name, phone, birthday, nationality). "me" variant: the profile
 * is resolved inside (ADR-0002) and provisioned on first use. Phone is
 * required and validated (liberal international format); nationality is an
 * optional ISO 3166-1 alpha-2 code.
 */
public interface PlayerProfileService {

    /** Whether the acting account's required info is saved (gate input). */
    boolean myProfileIsComplete();

    /**
     * Creates an unclaimed profile carrying the SHA-256 HASH of the given
     * raw claim token (the raw token exists exactly once — ADR-0003).
     */
    PlayerProfileDataValue registerUnclaimedProfile(String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions, String rawClaimToken);

    /**
     * Links an account to an unclaimed profile and clears the claim token;
     * the races surface as the honest business conflicts (translated here,
     * inside the owning module).
     */
    PlayerProfileDataValue linkAccount(UUID profileId, UUID accountId);

    /**
     * Replaces a pending profile's claim-token hash (one active link);
     * the version race surfaces as the honest already-claimed conflict.
     */
    PlayerProfileDataValue regenerateClaimToken(UUID profileId, String claimTokenHash);

    PlayerProfileDataValue applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions);
}
