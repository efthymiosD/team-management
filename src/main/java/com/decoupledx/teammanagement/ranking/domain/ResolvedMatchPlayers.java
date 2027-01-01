package com.decoupledx.teammanagement.ranking.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/// The resolved roster (FEAT-003): name → profile id in FIRST-APPEARANCE
/// order (the registration-order derivation's input) and the number of
/// historical profiles the batch created.
record ResolvedMatchPlayers(Map<String, UUID> ids, int created) {
    ResolvedMatchPlayers {
        ids = Collections.unmodifiableMap(new LinkedHashMap<>(ids));
    }
}
