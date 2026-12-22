package com.decoupledx.teammanagement.team.adapter.api;

import com.decoupledx.teammanagement.team.domain.PreferredPosition;
import java.util.UUID;

public record PlayerProfileInfo(UUID profileId, UUID accountId, String fullName, String email,
        String phone, String birthDate, String nationality,
        PreferredPosition preferredPosition, String photoPath, String claimToken) {
}
