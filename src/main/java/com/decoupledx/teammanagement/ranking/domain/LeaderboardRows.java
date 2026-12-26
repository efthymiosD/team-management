package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.playerprofile.adapter.api.CareerStatsInfo;
import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardRowDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class LeaderboardRows {

    private static final Comparator<LeaderboardRowDataValue> DISPLAY_ORDER = Comparator
            .comparing(LeaderboardRowDataValue::rank, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(LeaderboardRowDataValue::fullName)
            .thenComparing(LeaderboardRowDataValue::profileId);

    private LeaderboardRows() {
    }

    static List<LeaderboardRowDataValue> rank(List<PlayerStatsDataValue> season, List<CareerStatsInfo> career,
            Map<UUID, String> roster) {
        Map<UUID, CareerStatsInfo> careerById = new HashMap<>();
        Map<UUID, String> unranked = new HashMap<>(roster);
        for (CareerStatsInfo stats : career) {
            careerById.put(stats.profileId(), stats);
            unranked.putIfAbsent(stats.profileId(), stats.fullName());
        }
        season.stream().filter(row -> row.games() == 0)
                .forEach(row -> unranked.putIfAbsent(row.profileId(), row.fullName()));

        List<LeaderboardRowDataValue> rows = new ArrayList<>();
        for (PlayerStatsDataValue stats : season.stream().filter(row -> row.games() > 0)
                .sorted(LeaderboardRows::compare).toList()) {
            UUID profileId = stats.profileId();
            CareerStatsInfo totals = careerById.get(profileId);
            unranked.remove(profileId);
            rows.add(new LeaderboardRowDataValue(profileId, stats.fullName(), rows.size() + 1,
                    stats.games(), stats.wins(), stats.draws(), stats.losses(), stats.points(),
                    permille(stats), careerPoints(totals), tier(totals)));
        }
        unranked.forEach((profileId, name) -> {
            CareerStatsInfo totals = careerById.get(profileId);
            rows.add(new LeaderboardRowDataValue(profileId, name, null,
                    0, 0, 0, 0, 0, 0, careerPoints(totals), tier(totals)));
        });
        return rows;
    }

    static List<LeaderboardRowDataValue> ordered(List<LeaderboardRowDataValue> rows) {
        return rows.stream().sorted(DISPLAY_ORDER).toList();
    }

    private static int compare(PlayerStatsDataValue a, PlayerStatsDataValue b) {
        return RankingRules.compareSeasonRows(a.points(), permille(a), a.registrationOrder(),
                b.points(), permille(b), b.registrationOrder());
    }

    private static int permille(PlayerStatsDataValue stats) {
        return RankingRules.roundedWinRatePermille(stats.wins(), stats.games());
    }

    private static int careerPoints(CareerStatsInfo stats) {
        return stats == null ? 0 : stats.points();
    }

    private static String tier(CareerStatsInfo stats) {
        return stats == null ? null : RankingRules.tierFor(stats.points(), stats.games());
    }
}
