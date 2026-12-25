package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.Arrays;

public enum PreferredPosition {
    GK,
    DEFENDER,
    MIDFIELDER,
    ATTACKER;

    /** Null-safe: a null input maps to null (position-less players are legal). */
    public static PreferredPosition from(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return valueOf(raw.strip());
        } catch (IllegalArgumentException unknown) {
            throw new BusinessException(ErrorCode.PROFILE_FIELD_INVALID);
        }
    }

    /** Whether the raw posted value names one of the four roles. */
    public static boolean isKnown(String raw) {
        return raw != null && Arrays.stream(values())
                .anyMatch(role -> role.name().equals(raw.strip()));
    }
}
