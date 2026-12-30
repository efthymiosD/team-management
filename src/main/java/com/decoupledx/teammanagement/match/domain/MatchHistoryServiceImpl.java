package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchHistoryInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchHistoryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/// The match history read (REQ-24): recorded results joined to match
/// metadata (label, kick-off), the season sequence via the season edge and
/// the snapshot side names — members removed later remain visible. One
/// batched read per source (results, matches, seasons) — no N+1.
@RequiredArgsConstructor
class MatchHistoryServiceImpl implements MatchHistoryService {

    private final MatchPermissionsService permissions;
    private final MatchRepository matches;
    private final MatchResultRepository results;
    private final SeasonApi seasons;

    @Override
    public List<MatchHistoryInfo> history(UUID teamId) {
        permissions.requireMatchMember(teamId);
        List<MatchResultDataValue> recorded = results.findByTeam(teamId).stream()
                .filter(result -> result.matchId() != null)
                .toList();
        if (recorded.isEmpty()) {
            return List.of();
        }
        Map<UUID, MatchDataValue> matchesById = matches.findByTeam(teamId).stream()
                .collect(Collectors.toMap(MatchDataValue::id, Function.identity()));
        Map<UUID, Integer> seasonsById = seasons.seasons(teamId).stream()
                .collect(Collectors.toMap(SeasonInfo::seasonId, SeasonInfo::sequence));
        return recorded.stream()
                .map(result -> historyRow(result, matchesById, seasonsById))
                .filter(Objects::nonNull)
                .sorted((a, b) -> b.startsAt().compareTo(a.startsAt()))
                .toList();
    }

    /// A recorded result without its match row (deleted out-of-band) is
    /// skipped — the history record IS the match.
    private MatchHistoryInfo historyRow(MatchResultDataValue result,
            Map<UUID, MatchDataValue> matchesById, Map<UUID, Integer> seasonsById) {
        MatchDataValue match = matchesById.get(result.matchId());
        if (match == null) {
            return null;
        }
        Integer sequence = seasonsById.get(result.seasonId());
        // The season directory carries every team season; 0 is only the
        // anomaly fallback — the seasonId stays in the payload either way.
        return new MatchHistoryInfo(match.id(), match.label(), match.startsAt(),
                result.seasonId(), sequence == null ? 0 : sequence, result.scoreA(),
                result.scoreB(), side(result, ResultSide.A), side(result, ResultSide.B));
    }

    private static List<ResultParticipantInfo> side(MatchResultDataValue result, ResultSide side) {
        return result.sides().stream()
                .filter(assignment -> assignment.side() == side)
                .map(assignment -> new ResultParticipantInfo(assignment.profileId(),
                        assignment.fullName()))
                .toList();
    }
}
