package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.HistoricalResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.HistoricalResultsApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.ranking.domain.port.GlobalRatingService;
import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetSource;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyImportOutcomeDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyImportRepository;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyImportService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class LegacyImportServiceImpl implements LegacyImportService {

    private final TeamApi teams;
    private final LegacyDatasetSource source;
    private final LegacyImportRepository imports;
    private final MatchRatingFactsApi facts;
    private final HistoricalResultsApi matches;
    private final LegacyPlayerResolutionService players;
    private final StatsDerivationService standings;
    private final GlobalRatingService ratings;
    private final TransactionRunner tx;

    @Override
    public LegacyImportOutcomeDataValue importHistory(UUID teamId) {
        var team = teams.team(teamId);
        if (!team.viewerIsAdmin()) {
            throw new BusinessException(ErrorCode.NOT_TEAM_ADMIN);
        }
        UUID actor = team.members().stream().filter(TeamMemberInfo::mine).findFirst().orElseThrow().profileId();
        var dataset = source.load();
        return tx.run(() -> apply(teamId, actor, team.members(), dataset));
    }

    private LegacyImportOutcomeDataValue apply(UUID teamId, UUID actor, List<TeamMemberInfo> members,
            LegacyDatasetDataValue dataset) {
        facts.lockRevision();
        UUID imported = imports.importedTeam(dataset.id(), dataset.mappingVersion());
        if (teamId.equals(imported)) {
            return new LegacyImportOutcomeDataValue(0, 0);
        }
        if (imported != null || !imports.reserve(dataset.id(), dataset.mappingVersion(), teamId)) {
            throw new BusinessException(ErrorCode.LEGACY_IMPORT_CONFLICT);
        }
        var resolved = players.resolve(members, dataset);
        var games = dataset.games().stream().map(game -> new HistoricalResultInfo(game.row(),
                game.sourceLocal(), game.isoLocal(), game.tournament(), game.scoreA(), game.scoreB(),
                game.guestsA(), game.guestsB(), side(game.sideA(), resolved.ids()),
                side(game.sideB(), resolved.ids()))).toList();
        UUID seasonId = matches.insert(teamId, actor, dataset.id(), games);
        ratings.refresh();
        standings.seedHistoricalProjections(teamId, seasonId, dataset.roster().entrySet().stream()
                .map(row -> new HistoricalRegistrationDataValue(seasonId, resolved.ids().get(row.getValue()),
                        row.getKey(), row.getValue())).toList());
        return new LegacyImportOutcomeDataValue(resolved.created(), games.size());
    }

    private static List<ResultParticipantInfo> side(List<String> names, Map<String, UUID> ids) {
        return names.stream().map(name -> new ResultParticipantInfo(ids.get(name), name)).toList();
    }
}
