package com.decoupledx.teammanagement.ranking.adapter.persistence;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyGameDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

final class PinnedLegacyMapping {

    private static final String VERSION = "WORKBOOK_GUEST_TOURNAMENT_V1";
    private static final Set<Integer> TOURNAMENT = Set.of(27, 28, 29);
    private static final Set<Integer> GUEST_A = Set.of(10, 21, 23);
    private static final Set<Integer> GUEST_B = Set.of(24, 25);
    private static final int MAX_SIDE = 6;

    private PinnedLegacyMapping() {}

    static LegacyDatasetDataValue parse(String datasetId, JsonNode export) {
        Map<Integer, String> roster = roster(export.path("playersAndRankingSnapshot"));
        List<LegacyGameDataValue> games = games(export.path("completedMatchHistory"));
        if (roster.size() != 32 || games.size() != 28) {
            throw invalid();
        }
        return new LegacyDatasetDataValue(datasetId, VERSION, roster, games);
    }

    private static Map<Integer, String> roster(JsonNode players) {
        Map<Integer, String> roster = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        for (var player : array(players)) {
            var sourceRow = player.path("sourceRosterRow");
            if (sourceRow.isNull()) {
                continue;
            }
            int row = integer(sourceRow, 1);
            String name = text(player.path("name"), 200);
            if (roster.putIfAbsent(row, name) != null || !names.add(name)) {
                throw invalid();
            }
        }
        return roster;
    }

    private static List<LegacyGameDataValue> games(JsonNode history) {
        List<LegacyGameDataValue> games = new ArrayList<>();
        Set<Integer> sourceRows = new HashSet<>();
        for (var game : array(history)) {
            int row = integer(game.path("sourceRow"), 1);
            if (!sourceRows.add(row)) {
                throw invalid();
            }
            String date = timePart(game.path("date"), 40);
            String start = timePart(game.path("start"), 24);
            String isoLocal = date.isBlank() || start.isBlank() ? null : date + "T" + start;
            games.add(new LegacyGameDataValue(row, date + " " + start, isoLocal, TOURNAMENT.contains(row),
                    integer(game.path("teamAScore"), 0), integer(game.path("teamBScore"), 0),
                    GUEST_A.contains(row) ? 1 : 0, GUEST_B.contains(row) ? 1 : 0,
                    side(game.path("teamA")), side(game.path("teamB"))));
        }
        return games;
    }

    private static List<String> side(JsonNode players) {
        if (players.isEmpty() || players.size() > MAX_SIDE) {
            throw invalid();
        }
        List<String> names = new ArrayList<>();
        for (var player : array(players)) {
            names.add(text(player, 200));
        }
        return names;
    }

    private static JsonNode array(JsonNode node) {
        if (!node.isArray()) {
            throw invalid();
        }
        return node;
    }

    private static int integer(JsonNode node, int minimum) {
        if (!node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() < minimum) {
            throw invalid();
        }
        return node.intValue();
    }

    private static String text(JsonNode node, int limit) {
        if (!node.isString() || node.stringValue().isBlank() || node.stringValue().length() > limit) {
            throw invalid();
        }
        return node.stringValue();
    }

    private static String timePart(JsonNode node, int limit) {
        if (node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (!node.isString() || node.stringValue().length() > limit) {
            throw invalid();
        }
        return node.stringValue();
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.LEGACY_IMPORT_INVALID);
    }
}
