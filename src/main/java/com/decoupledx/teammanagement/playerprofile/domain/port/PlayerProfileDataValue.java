package com.decoupledx.teammanagement.playerprofile.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.Builder;

@Builder
public record PlayerProfileDataValue(
        UUID id,
        String fullName,
        String phone,
        LocalDate birthDate,
        String nationality,
        List<PreferredPosition> preferredPositions,
        String photoPath,
        UUID accountId,
        String claimTokenHash,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public PlayerProfileDataValue {
        preferredPositions = preferredPositions == null ? List.of() : List.copyOf(preferredPositions);
    }
}
