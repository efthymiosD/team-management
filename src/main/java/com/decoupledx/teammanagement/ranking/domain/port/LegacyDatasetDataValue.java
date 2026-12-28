package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;
import java.util.Map;

public record LegacyDatasetDataValue(String id, String mappingVersion, Map<Integer, String> roster,
        List<LegacyGameDataValue> games) {

    public LegacyDatasetDataValue {
        roster = Map.copyOf(roster);
        games = List.copyOf(games);
    }
}
