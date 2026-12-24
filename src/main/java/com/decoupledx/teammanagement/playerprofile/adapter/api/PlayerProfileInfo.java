package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.util.List;
import java.util.UUID;

public record PlayerProfileInfo(UUID profileId, UUID accountId, String fullName, String email,
        String phone, String birthDate, String nationality,
        List<PreferredPosition> preferredPositions, String photoPath, String claimToken) {
}
