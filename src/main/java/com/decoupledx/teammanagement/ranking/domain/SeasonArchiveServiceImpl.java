package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveRepository;
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class SeasonArchiveServiceImpl implements SeasonArchiveService {

    private final SeasonApi seasons;
    private final MatchApi matches;
    private final TeamApi teams;
    private final PlayerProfileApi players;
    private final StatsRepository stats;
    private final RegistrationOrderService registration;
    private final SeasonArchiveRepository archives;
    private final TransactionRunner tx;

    @Override
    public void archive(UUID teamId, UUID seasonId) {
        tx.run(() -> {
            stats.lockTeamProjection(teamId);
            if (archives.exists(teamId, seasonId)) {
                return;
            }
            var closedSeasons = Set.copyOf(seasons.closedSeasonsThrough(teamId, seasonId));
            if (!closedSeasons.isEmpty()) {
                snapshot(teamId, seasonId, closedSeasons);
            }
        });
    }

    private void snapshot(UUID teamId, UUID seasonId, Set<UUID> closedSeasons) {
        // A delayed reaction may already see results stamped into the next season.
        var results = matches.resultsForTeam(teamId).stream()
                .filter(result -> closedSeasons.contains(result.seasonId())).toList();
        var historical = stats.historicalRegistrations(teamId).stream()
                .filter(row -> closedSeasons.contains(row.seasonId())).toList();
        var totals = new ResultStatistics(seasonId, results, historical);
        var orders = registration.allocateMissing(teamId, totals.profilesInResultOrder());
        var roster = players.profilesByIds(teams.rosterProfileIds(teamId)).stream().collect(Collectors.toMap(
                PlayerProfileInfo::profileId, PlayerProfileInfo::fullName));
        archives.insert(teamId, seasonId,
                LeaderboardRows.rank(totals.seasonRows(teamId, seasonId, orders), totals.careerRows(), roster));
    }
}
