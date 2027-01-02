package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchHistoryInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchHistoryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/// The match history read (REQ-24 + FEAT-003): recorded results joined to
/// match metadata (label, kick-off) for app rows and to the result path's
/// own label + played time for imported rows (matchId NULL), the season
/// sequence via the season edge and the snapshot side names — members
/// removed later remain visible. One batched read per source (results,
/// matches, seasons) — no N+1. The per-side power totals (FEAT-004) ride one
/// alias-then-batch display read for the whole page; the flag read and the
/// platform-admin bypass resolve here in the domain (ADR-0002).
@RequiredArgsConstructor
class MatchHistoryServiceImpl implements MatchHistoryService {

    private final MatchPermissionsService permissions;
    private final MatchRepository matches;
    private final MatchResultRepository results;
    private final SeasonApi seasons;
    private final CurrentAccountApi accounts;
    private final HistoryPowerResolver powerResolver;
    private final boolean powerVisible;

    @Override
    public List<MatchHistoryInfo> history(UUID teamId) {
        permissions.requireMatchMember(teamId);
        List<MatchResultDataValue> recorded = results.findByTeam(teamId);
        if (recorded.isEmpty()) {
            return List.of();
        }
        Map<UUID, MatchDataValue> matchesById = matches.findByTeam(teamId).stream()
                .collect(Collectors.toMap(MatchDataValue::id, Function.identity()));
        Map<UUID, Integer> seasonsById = seasons.seasons(teamId).stream()
                .collect(Collectors.toMap(SeasonInfo::seasonId, SeasonInfo::sequence));
        boolean showPower = powerVisible || accounts.isAdministrator();
        Map<UUID, Integer> powers = showPower ? powerResolver.resolve(participantIds(recorded)) : Map.of();
        return recorded.stream()
                .map(result -> historyRow(result, matchesById, seasonsById, powers, showPower))
                .filter(Objects::nonNull)
                .sorted((a, b) -> b.startsAt().compareTo(a.startsAt()))
                .toList();
    }

    /// Every participant across the page — including rows later skipped for
    /// a missing match — so the resolver batches once regardless of count.
    private static Set<UUID> participantIds(List<MatchResultDataValue> recorded) {
        return recorded.stream()
                .flatMap(result -> result.sides().stream())
                .map(assignment -> assignment.profileId())
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /// An app-recorded result without its match row (deleted out-of-band) is
    /// skipped — the history record IS the match. Imported rows need no
    /// match: label + kick-off ride the result path (import_label + played_at).
    private MatchHistoryInfo historyRow(MatchResultDataValue result,
            Map<UUID, MatchDataValue> matchesById, Map<UUID, Integer> seasonsById, Map<UUID, Integer> powers,
            boolean showPower) {
        String label;
        Instant startsAt;
        boolean imported = result.matchId() == null;
        if (imported) {
            label = result.importLabel();
            startsAt = result.playedAt();
        } else {
            MatchDataValue match = matchesById.get(result.matchId());
            if (match == null) {
                return null;
            }
            label = match.label();
            startsAt = match.startsAt();
        }
        Integer sequence = seasonsById.get(result.seasonId());
        // The season directory carries every team season; 0 is only the
        // anomaly fallback — the seasonId stays in the payload either way.
        List<ResultParticipantInfo> sideA = side(result, ResultSide.A);
        List<ResultParticipantInfo> sideB = side(result, ResultSide.B);
        return new MatchHistoryInfo(result.matchId(), imported, label, startsAt,
                result.seasonId(), sequence == null ? 0 : sequence, result.scoreA(),
                result.scoreB(), sideA, sideB, result.guestsA(), result.guestsB(),
                showPower ? powerResolver.sideTotal(sideA, powers) : null,
                showPower ? powerResolver.sideTotal(sideB, powers) : null);
    }

    private static List<ResultParticipantInfo> side(MatchResultDataValue result, ResultSide side) {
        return result.sides().stream()
                .filter(assignment -> assignment.side() == side)
                .map(assignment -> new ResultParticipantInfo(assignment.profileId(),
                        assignment.fullName()))
                .toList();
    }
}
