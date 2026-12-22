package com.decoupledx.teammanagement.team.domain.port;

import com.decoupledx.teammanagement.team.domain.PreferredPosition;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Builder;

@Builder
public record PlayerProfileDataValue(
        UUID id,
        String fullName,
        String phone,
        LocalDate birthDate,
        String nationality,
        PreferredPosition preferredPosition,
        String photoPath,
        UUID accountId,
        String claimTokenHash,
        Instant createdAt,
        Instant updatedAt,
        long version) {
}
