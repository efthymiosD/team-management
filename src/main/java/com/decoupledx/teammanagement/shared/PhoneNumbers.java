package com.decoupledx.teammanagement.shared;

import java.util.regex.Pattern;

/// Canonical phone semantics (FEAT-003 REQ-15, decision D7): the stored
/// value is ALWAYS `+<country code><digits>` with NO separators. Spaces,
/// dashes and parentheses are stripped on write; a leading `00` country-code
/// prefix normalizes to `+`; a value WITHOUT a country code is INVALID.
/// Any valid `+<country code>` is accepted (D10). The one core is shared by
/// every phone-writing surface: the import, the admin single-add and the
/// self-service profile save; presentation spacing stays display-only.
public final class PhoneNumbers {

    /// The canonical stored shape: `+` then 7–20 digits (country code + number).
    public static final Pattern CANONICAL = Pattern.compile("^\\+[0-9]{7,20}$");

    private static final Pattern SEPARATORS = Pattern.compile("[\\s()\\-]");

    private PhoneNumbers() {}

    /// The canonical value of a NON-BLANK input, or null for a null/blank
    /// one (the optional-phone regimes decide presence themselves).
    /// Throws IllegalArgumentException when the value cannot be a valid
    /// international number — the caller translates to its own error code.
    public static String normalize(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        String unified = SEPARATORS.matcher(trimmed).replaceAll("");
        if (unified.startsWith("00")) {
            unified = "+" + unified.substring(2);
        }
        if (!CANONICAL.matcher(unified).matches()) {
            throw new IllegalArgumentException(
                    "phone must be an international number with a country code, e.g. +306945550001");
        }
        return unified;
    }
}
