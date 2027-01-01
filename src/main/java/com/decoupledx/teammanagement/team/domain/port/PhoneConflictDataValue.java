package com.decoupledx.teammanagement.team.domain.port;

/// One entry of the D9 phone-conflict warning (FEAT-003): the NORMALIZED
/// phone, the name of the team the existing profile belongs to (null when
/// the profile has no membership yet) and whether the profile is claimed.
/// Minimal by design — no names, no PII beyond the submitted phone.
public record PhoneConflictDataValue(String phone, String teamName, boolean claimed) {
}
