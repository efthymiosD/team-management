package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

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

    static Set<String> names() {
        return Arrays.stream(values()).map(Enum::name).collect(Collectors.toSet());
    }
}
