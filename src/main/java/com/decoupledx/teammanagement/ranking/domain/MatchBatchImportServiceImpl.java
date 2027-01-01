package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.HistoricalReplacementInfo;
import com.decoupledx.teammanagement.match.adapter.api.HistoricalResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.HistoricalResultsApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.ranking.domain.port.GlobalRatingService;
import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.ImportBatchRepository;
import com.decoupledx.teammanagement.ranking.domain.port.ImportedKickoffDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.KickoffConflictDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchImportOutcomeDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchImportService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.shared.PayloadConflictException;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/// Batch completed-match import (FEAT-003, plan v2): keeps the historical
/// import's fan-out — TeamApi authz + roster, name resolution,
/// `facts.lockRevision`, `HistoricalResultsApi.insert`, `ratings.refresh`,
/// `standings.seedHistoricalProjections` — replacing the operator-file
/// source with request payloads. IDENTITY is the team + NORMALIZED KICK-OFF
/// INSTANT (decision D12): a kick-off already imported for the team is a
/// DUPLICATE resolved interactively — 409 with the duplicates payload
/// first; the confirmed re-submit carries REPLACE (existing imported rows
/// overwritten in place, row identity + season stamp preserved, projections
/// re-run) or SKIP (those rows excluded). Kick-off collisions with
/// app-scheduled (Match-row) games are SKIP-ONLY. Serialized per team
/// (advisory lock, D11). All-or-nothing.
@RequiredArgsConstructor
class MatchBatchImportServiceImpl implements MatchBatchImportService {

    private final TeamApi teams;
    private final ImportBatchRepository batches;
    private final MatchRatingFactsApi facts;
    private final HistoricalResultsApi matches;
    private final MatchNameResolutionService players;
    private final StatsDerivationService standings;
    private final GlobalRatingService ratings;
    private final RegistrationOrderService registration;
    private final int maxGames;
    private final TransactionRunner tx;

    @Override
    public MatchBatchImportOutcomeDataValue importHistoricalMatches(UUID teamId,
            MatchBatchDataValue batch) {
        var team = teams.team(teamId);
        if (!team.viewerIsAdmin()) {
            throw new BusinessException(ErrorCode.NOT_TEAM_ADMIN);
        }
        UUID actor = team.members().stream().filter(TeamMemberInfo::mine).findFirst().orElseThrow().profileId();
        String batchRef = MatchImportRules.assertBatchRef(batch.batchRef());
        String kickOffAction = MatchImportRules.assertKickOffAction(batch.kickOffAction());
        List<MatchBatchGameDataValue> games = MatchImportRules.validated(batch, maxGames);
        String hash = MatchBatchIdentity.canonicalHash(teamId, games);
        return tx.run(() -> apply(teamId, actor, team.members(), batchRef, kickOffAction, hash, games));
    }

    private MatchBatchImportOutcomeDataValue apply(UUID teamId, UUID actor,
            List<TeamMemberInfo> members, String batchRef, String kickOffAction, String hash,
            List<MatchBatchGameDataValue> games) {
        teams.lockImport(teamId);
        facts.lockRevision();
        Map<Instant, MatchBatchGameDataValue> submitted = submittedByKickOff(games);
        Map<Instant, ImportedKickoffDataValue> existing = batches
                .existingByKickOffs(teamId, submitted.keySet()).stream()
                .collect(Collectors.toMap(ImportedKickoffDataValue::kickOff, row -> row,
                        (first, _) -> first, LinkedHashMap::new));
        Map<Instant, ImportedKickoffDataValue> conflicts = existing.entrySet().stream()
                .filter(entry -> !entry.getValue().appMatch())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (first, _) -> first, LinkedHashMap::new));
        if (conflicts.isEmpty() || kickOffAction != null) {
            return commit(teamId, actor, members, batchRef, hash, submitted, existing, conflicts,
                    kickOffAction);
        }
        throw new PayloadConflictException(ErrorCode.IMPORT_KICKOFF_CONFLICT,
                Map.of("kickOffConflicts", kickOffConflicts(conflicts)));
    }

    /// The D12 duplicates payload: the duplicated entries' EXISTING data
    /// (kick-off + label + score) — no PII.
    private static List<KickoffConflictDataValue> kickOffConflicts(
            Map<Instant, ImportedKickoffDataValue> conflicts) {
        return conflicts.values().stream()
                .map(row -> new KickoffConflictDataValue(row.kickOff().toString(), row.label(),
                        row.scoreA(), row.scoreB()))
                .toList();
    }

    private MatchBatchImportOutcomeDataValue commit(UUID teamId, UUID actor,
            List<TeamMemberInfo> members, String batchRef, String hash,
            Map<Instant, MatchBatchGameDataValue> submitted,
            Map<Instant, ImportedKickoffDataValue> existing,
            Map<Instant, ImportedKickoffDataValue> conflicts, String kickOffAction) {
        // App-scheduled (Match-row) collisions are SKIP-ONLY — an import
        // never replaces a live match row.
        Set<Instant> skips = existing.values().stream()
                .filter(ImportedKickoffDataValue::appMatch)
                .map(ImportedKickoffDataValue::kickOff)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Instant, ImportedKickoffDataValue> replaces = new LinkedHashMap<>();
        if ("SKIP".equals(kickOffAction)) {
            skips.addAll(conflicts.keySet());
        } else if ("REPLACE".equals(kickOffAction)) {
            replaces.putAll(conflicts);
        }
        List<MatchBatchGameDataValue> inserts = submitted.entrySet().stream()
                .filter(entry -> !skips.contains(entry.getKey()) && !replaces.containsKey(entry.getKey()))
                .map(Map.Entry::getValue)
                .toList();
        // A confirmed REPLACE re-resolves WITHOUT re-creating historical
        // profiles: the replaced rows' side mappings are the resolution's
        // historical tier (roster still wins).
        Map<String, UUID> knownNames = new LinkedHashMap<>();
        for (ImportedKickoffDataValue conflict : replaces.values()) {
            knownNames.putAll(conflict.sides());
        }
        List<MatchBatchGameDataValue> processed = new ArrayList<>(inserts.size() + replaces.size());
        processed.addAll(inserts);
        processed.addAll(replaces.keySet().stream().map(submitted::get).toList());
        ResolvedMatchPlayers resolved = players.resolve(members,
                new MatchBatchDataValue(batchRef, kickOffAction, processed), knownNames);
        UUID batchId = batches.record(teamId, batchRef, hash, submitted.size());
        UUID seasonId = null;
        int imported = 0;
        if (!inserts.isEmpty()) {
            seasonId = matches.insert(teamId, actor, batchId.toString(),
                    rows(teamId, inserts, resolved.ids()));
            imported = inserts.size();
            seedRoster(teamId, seasonId, resolved.ids());
        }
        int replaced = 0;
        Set<UUID> replacedSeasons = new LinkedHashSet<>();
        if (!replaces.isEmpty()) {
            Map<Instant, HistoricalResultInfo> builtRows = rows(teamId, replaces.keySet().stream()
                    .map(submitted::get).toList(), resolved.ids()).stream()
                    .collect(Collectors.toMap(row -> row.kickOff().toInstant(), row -> row,
                            (first, _) -> first, LinkedHashMap::new));
            matches.replaceImported(actor, replaces.entrySet().stream()
                    .map(entry -> new HistoricalReplacementInfo(entry.getValue().resultId(),
                            builtRows.get(entry.getKey())))
                    .toList());
            replaced = replaces.size();
            replaces.values().forEach(row -> replacedSeasons.add(row.seasonId()));
        }
        for (UUID season : replacedSeasons) {
            seedRoster(teamId, season, resolved.ids());
        }
        ratings.refresh();
        if (seasonId == null && replacedSeasons.size() == 1) {
            seasonId = replacedSeasons.iterator().next();
        }
        return new MatchBatchImportOutcomeDataValue(imported, replaced, resolved.created(),
                seasonId, hash);
    }

    private void seedRoster(UUID teamId, UUID seasonId, Map<String, UUID> resolvedIds) {
        List<HistoricalRegistrationDataValue> roster = registration.deriveRoster(teamId, seasonId,
                resolvedIds);
        standings.seedHistoricalProjections(teamId, seasonId, roster);
    }

    private static Map<Instant, MatchBatchGameDataValue> submittedByKickOff(
            List<MatchBatchGameDataValue> games) {
        Map<Instant, MatchBatchGameDataValue> byKickOff = new LinkedHashMap<>();
        for (var game : games) {
            byKickOff.put(OffsetDateTime.parse(game.kickOff()).toInstant(), game);
        }
        return byKickOff;
    }

    private static List<HistoricalResultInfo> rows(UUID teamId, List<MatchBatchGameDataValue> games,
            Map<String, UUID> resolved) {
        List<HistoricalResultInfo> rows = new ArrayList<>(games.size());
        for (var game : games) {
            rows.add(new HistoricalResultInfo(game.row(), game.label(),
                    OffsetDateTime.parse(game.kickOff()), game.scoreA(), game.scoreB(),
                    game.guestsA(), game.guestsB(), fingerprint(teamId, game),
                    side(game.sideA(), resolved), side(game.sideB(), resolved)));
        }
        return rows;
    }

    private static String fingerprint(UUID teamId, MatchBatchGameDataValue game) {
        return MatchBatchIdentity.fingerprint(teamId, OffsetDateTime.parse(game.kickOff()),
                game.scoreA(), game.scoreB(), game.sideA(), game.sideB());
    }

    private static List<ResultParticipantInfo> side(List<String> names, Map<String, UUID> resolved) {
        return names.stream().map(name -> new ResultParticipantInfo(resolved.get(name), name)).toList();
    }
}
