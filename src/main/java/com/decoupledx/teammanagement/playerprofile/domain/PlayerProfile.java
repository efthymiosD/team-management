package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.shared.PhoneNumbers;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/// A person who participates in games — deliberately NOT an account. Profiles
/// may initially exist without an account (admin-created, claimable later via
/// a per-profile token); account linking is optional and unique (one profile
/// per account). Photos live in the uploads directory, referenced by web path
/// (ADR-0002). The contact set is a validated phone number (required on save)
/// plus an optional birthday; nationality is an ISO 3166-1 alpha-2 code.
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class PlayerProfile {

    static final int NAME_MAX_LENGTH = 200;

    /// The canonical international shape (FEAT-003 REQ-15): `+<digits>` with
    /// NO separators — the shared core in `PhoneNumbers` is the single rule.
    private static final Pattern PHONE = PhoneNumbers.CANONICAL;

    /// ISO 3166-1 alpha-2: exactly two uppercase letters.
    private static final Pattern COUNTRY_CODE = Pattern.compile("^[A-Z]{2}$");

    private static final int BIRTH_YEAR_MIN = 1900;

    private UUID id;
    private String fullName;
    private String phone;
    private LocalDate birthDate;
    private String nationality;
    private List<PreferredPosition> preferredPositions = List.of();
    private String photoPath;

    @Setter
    private UUID accountId;

    @Setter
    private String claimTokenHash;

    private Instant createdAt;
    private Instant updatedAt;
    private long version;

    private PlayerProfile(UUID id, String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions, String photoPath,
            UUID accountId, String claimTokenHash, Instant createdAt, Instant updatedAt,
            long version) {
        this.id = id;
        this.fullName = fullName;
        this.phone = phone;
        this.birthDate = birthDate;
        this.nationality = nationality;
        this.preferredPositions = preferredPositions == null ? List.of() : List.copyOf(preferredPositions);
        this.photoPath = photoPath;
        this.accountId = accountId;
        this.claimTokenHash = claimTokenHash;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    static PlayerProfile forAccount(UUID accountId, String displayName, Instant now) {
        var profile = newProfile(displayName, now);
        profile.accountId = Objects.requireNonNull(accountId, "account id must not be null");
        return profile;
    }

    static PlayerProfile historical(String fullName, Instant now) {
        return newProfile(fullName, now);
    }

    // Unlike self-service edits, registration and legacy import permit absent positions.
    static PlayerProfile unclaimed(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions,
            String claimTokenHash, Instant now) {
        var profile = newProfile(fullName, now);
        profile.phone = normalizePhone(phone, false);
        profile.birthDate = validateBirthDate(birthDate, now);
        profile.nationality = normalizeNationality(nationality);
        profile.preferredPositions = validatePositions(preferredPositions, false);
        profile.claimTokenHash = Objects.requireNonNull(claimTokenHash, "claim token hash must not be null");
        return profile;
    }

    private static PlayerProfile newProfile(String fullName, Instant now) {
        var profile = new PlayerProfile();
        profile.id = UUID.randomUUID();
        profile.fullName = validateName(fullName);
        profile.createdAt = now;
        profile.updatedAt = now;
        return profile;
    }

    static PlayerProfile from(PlayerProfileDataValue data) {
        return new PlayerProfile(data.id(), data.fullName(), data.phone(), data.birthDate(),
                data.nationality(), data.preferredPositions(), data.photoPath(),
                data.accountId(), data.claimTokenHash(),
                data.createdAt(), data.updatedAt(), data.version());
    }

    PlayerProfileDataValue toData() {
        return PlayerProfileDataValue.builder()
                .id(id)
                .fullName(fullName)
                .phone(phone)
                .birthDate(birthDate)
                .nationality(nationality)
                .preferredPositions(preferredPositions)
                .photoPath(photoPath)
                .accountId(accountId)
                .claimTokenHash(claimTokenHash)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .version(version)
                .build();
    }

    /// Claiming: binds the acting account and consumes the claim token (single use).
    void linkAccount(UUID accountId, Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "account id must not be null");
        this.updatedAt = now;
    }

    void clearClaimTokenHash(Instant now) {
        this.claimTokenHash = null;
        this.updatedAt = now;
    }

    /// Self-service profile edit — the full field set (name included).
    /// Phone is REQUIRED and validated (liberal international format);
    /// birthday must be a plausible past date; nationality must be an ISO
    /// 3166-1 alpha-2 code (blank normalizes to null).
    void updateDetails(String fullName, String phone, LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions, Instant now) {
        this.fullName = validateName(fullName);
        this.phone = normalizePhone(phone, true);
        this.birthDate = validateBirthDate(birthDate, now);
        this.nationality = normalizeNationality(nationality);
        this.preferredPositions = validatePositions(preferredPositions, true);
        this.updatedAt = now;
    }

    void applyPhoto(String photoPath, Instant now) {
        Objects.requireNonNull(photoPath, "photo path must not be null");
        this.photoPath = photoPath;
        this.updatedAt = now;
    }

    boolean isComplete() {
        return phone != null && !preferredPositions.isEmpty();
    }

    /// The ordered preferred-position list: NO duplicates (the balancer
    /// counts a multi-position player in EVERY listed bucket, so repeats
    /// would double-count). `required` separates the two regimes: the
    /// self-service save needs AT LEAST ONE role; the admin registration may
    /// create a position-less profile (the player completes it at first
    /// login via the completeness gate).
    private static List<PreferredPosition> validatePositions(
            List<PreferredPosition> preferredPositions, boolean required) {
        if (preferredPositions == null || preferredPositions.isEmpty()) {
            if (required) {
                throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
            }
            return List.of();
        }
        Set<PreferredPosition> seen = new LinkedHashSet<>();
        for (PreferredPosition role : preferredPositions) {
            if (!seen.add(Objects.requireNonNull(role, "role must not be null"))) {
                throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
            }
        }
        return List.copyOf(seen);
    }

    private static String validateName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("player name must not be null");
        }
        String trimmed = name.strip();
        if (trimmed.isEmpty() || trimmed.length() > NAME_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
        }
        return trimmed;
    }

    /// Phone is the required contact field on self-service save: a blank
    /// value is a validation error there; admin-registered unclaimed profiles
    /// may exist without one (required=false) until claimed. A non-blank
    /// value is CANONICALIZED on write (separators stripped, `00` → `+`);
    /// a value without a country code is always an error.
    private static String normalizePhone(String phone, boolean required) {
        String canonical;
        try {
            canonical = PhoneNumbers.normalize(phone);
        } catch (IllegalArgumentException missingCountryCode) {
            throw new BusinessException(ErrorCode.PHONE_FIELD_INVALID);
        }
        if (canonical == null && required) {
            throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
        }
        return canonical;
    }

    private static LocalDate validateBirthDate(LocalDate birthDate, Instant now) {
        if (birthDate == null) {
            return null;
        }
        if (birthDate.isAfter(LocalDate.ofInstant(now, ZoneOffset.UTC))
                || birthDate.getYear() < BIRTH_YEAR_MIN) {
            throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
        }
        return birthDate;
    }

    /// Nationality is optional; a given value must be an ISO 3166-1 alpha-2
    /// code (the searchable dropdown supplies codes; flags are presentation).
    private static String normalizeNationality(String nationality) {
        if (nationality == null) {
            return null;
        }
        String trimmed = nationality.strip().toUpperCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return null;
        }
        if (!COUNTRY_CODE.matcher(trimmed).matches()) {
            throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
        }
        return trimmed;
    }
}
