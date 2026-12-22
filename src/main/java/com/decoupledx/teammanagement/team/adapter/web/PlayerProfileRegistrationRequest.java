package com.decoupledx.teammanagement.team.adapter.web;

import com.decoupledx.teammanagement.team.domain.PreferredPosition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * The admin member registration: the preferred position is
 * REQUIRED and enum-typed — a missing value fails bean validation (422); an
 * unknown name fails JSON binding cleanly (400). No string pattern checks.
 */
record PlayerProfileRegistrationRequest(
        @NotBlank @Size(max = 200) String fullName,

        @Size(max = 32) String phone,

        LocalDate birthDate,

        @Size(max = 2) String nationality,

        @NotNull PreferredPosition preferredPosition) {
}
