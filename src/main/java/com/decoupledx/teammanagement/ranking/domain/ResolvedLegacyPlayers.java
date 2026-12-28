package com.decoupledx.teammanagement.ranking.domain;

import java.util.Map;
import java.util.UUID;

record ResolvedLegacyPlayers(Map<String, UUID> ids, int created) {
    ResolvedLegacyPlayers {
        ids = Map.copyOf(ids);
    }
}
