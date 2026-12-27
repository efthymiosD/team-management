package com.decoupledx.teammanagement.playerprofile.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface PlayerClaimService {

    /// Creates a pending profile and returns the raw token at issuance only.
    IssuedClaimDataValue registerUnclaimedProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions);

    /// Replaces the active link and returns its fresh token.
    IssuedClaimDataValue regenerateClaimToken(UUID profileId);

    ProfileContactDataValue profileByClaimToken(String rawToken);

    /// Resolves identity outside the caller's claim transaction.
    PreparedClaimDataValue prepareClaim(String rawToken);

    void lockClaimIdentityChanges();

    /// Consumes the token within the caller's transaction; the existing profile wins a merge.
    ProfileContactDataValue redeemClaim(PreparedClaimDataValue claim, String rawToken);

    void deleteUnclaimedProfile(UUID profileId);
}
