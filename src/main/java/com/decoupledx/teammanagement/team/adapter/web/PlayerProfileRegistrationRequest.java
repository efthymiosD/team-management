package com.decoupledx.teammanagement.team.adapter.web;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * The admin member registration: the preferred positions are an OPTIONAL
 * ordered multi-selection — an absent/empty list creates a position-less
 * profile (the player completes it at first login via the completeness
 * gate); provided values are enum-typed (an unknown name fails JSON binding
 * cleanly, 400) and the domain rejects duplicates.
 */
record PlayerProfileRegistrationRequest(
        @NotBlank @Size(max = 200) String fullName,

        @Size(max = 32) String phone,

        LocalDate birthDate,

        @Size(max = 2) String nationality,

        List<PreferredPosition> preferredPositions) {
}
