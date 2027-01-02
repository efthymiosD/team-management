package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.adapter.api.LeaderboardInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.LeaderboardRowInfo;
import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardRowDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardService;
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveRepository;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class LeaderboardServiceImpl implements LeaderboardService {

    private static final int TOP_SIZE = 20;

    private final TeamApi teams;
    private final SeasonApi seasons;
    private final PlayerProfileApi players;
    private final StatsRepository stats;
    private final SeasonArchiveRepository archives;
    private final TransactionRunner tx;
    private final CurrentAccountApi accounts;
    private final boolean powerVisible;

    @Override
    public LeaderboardInfo leaderboard(UUID teamId, UUID seasonId) {
        var roster = teams.team(teamId).members().stream().collect(Collectors.toMap(
                TeamMemberInfo::profileId, TeamMemberInfo::fullName));
        return tx.runReadOnly(() -> {
            stats.lockTeamProjectionForRead(teamId);
            return read(teamId, seasonId, roster);
        });
    }

    private LeaderboardInfo read(UUID teamId, UUID seasonId, Map<UUID, String> roster) {
        var history = seasons.seasonHistory(teamId);
        var open = history.isEmpty() ? null : history.getLast();
        if (seasonId == null || (open != null && open.seasonId().equals(seasonId))) {
            return live(teamId, open, roster);
        }
        var selected = history.stream().filter(season -> season.seasonId().equals(seasonId))
                .findFirst().orElseThrow(() -> new BusinessException(ErrorCode.SEASON_NOT_FOUND));
        if (!archives.exists(teamId, seasonId)) {
            return view(selected, true, true, List.of());
        }
        return view(selected, true, false, archives.rows(teamId, seasonId));
    }

    private LeaderboardInfo live(UUID teamId, SeasonInfo open, Map<UUID, String> roster) {
        if (open == null) {
            return view(null, false, false, LeaderboardRows.rank(List.of(), List.of(), roster));
        }
        var rows = LeaderboardRows.rank(stats.seasonOfTeam(teamId, open.seasonId()),
                players.careerStats(teamId, stats.registrationOrders(teamId).keySet()), roster);
        return view(open, false, false, rows);
    }

    private LeaderboardInfo view(SeasonInfo season, boolean archived, boolean pending,
            List<LeaderboardRowDataValue> rows) {
        var ordered = LeaderboardRows.ordered(rows);
        var powers = displayPowers(ordered);
        var fullList = ordered.stream().map(row -> rowView(row, powers)).toList();
        var top20 = fullList.stream().filter(row -> row.rank() != null).limit(TOP_SIZE).toList();
        return new LeaderboardInfo(season == null ? null : season.seasonId(),
                season == null ? 1 : season.sequence(), archived, pending, top20, fullList);
    }

    /// Live AND archived rows show display-time (current) power — ONE batched
    /// display read per view (the API itself resolves unrated profiles to the
    /// configured default). The flag read and the platform-admin bypass
    /// resolve here in the domain (ADR-0002, the ProposalViewsService
    /// precedent).
    private Map<UUID, Integer> displayPowers(List<LeaderboardRowDataValue> rows) {
        if (rows.isEmpty() || !(powerVisible || accounts.isAdministrator())) {
            return Map.of();
        }
        var powers = players.powerProfiles(rows.stream().map(LeaderboardRowDataValue::profileId).toList())
                .stream().collect(Collectors.toMap(row -> row.profileId(), row -> row.power(), (a, b) -> a,
                        HashMap::new));
        for (LeaderboardRowDataValue row : rows) {
            powers.putIfAbsent(row.profileId(), defaultPower());
        }
        return powers;
    }

    private int defaultPower() {
        return (int) Math.round(players.scoringPower(players.initialRating().mean()));
    }

    private LeaderboardRowInfo rowView(LeaderboardRowDataValue row, Map<UUID, Integer> powers) {
        return new LeaderboardRowInfo(row.profileId(), row.fullName(), row.rank(), row.games(), row.wins(),
                row.draws(), row.losses(), row.points(), row.winRatePermille(),
                BigDecimal.valueOf(row.winRatePermille(), 1), row.careerPoints(), row.careerTier(),
                powers.get(row.profileId()));
    }
}
