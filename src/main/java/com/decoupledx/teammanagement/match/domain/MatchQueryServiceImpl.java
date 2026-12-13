package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MatchQueryServiceImpl implements MatchQueryService {

    private final MatchPermissionsService permissions;
    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchViewsService views;
    private final Clock clock;

    @Override
    public List<MatchInfo> list(UUID teamId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        List<MatchDataValue> teamMatches = matches.findByTeam(teamId);
        if (teamMatches.isEmpty()) {
            return List.of();
        }
        List<UUID> matchIds = teamMatches.stream().map(MatchDataValue::id).toList();
        Instant now = clock.instant();
        return views.list(teamMatches,
                ballots.ballotCounts(matchIds),
                ballots.ballotMatchIdsOf(matchIds, viewer),
                matches.snapshotsByMatches(kickedOffIds(teamMatches, now)),
                now);
    }

    @Override
    public MatchInfo detail(UUID teamId, UUID matchId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        MatchDataValue match = matches.find(matchId);
        if (match == null || !match.teamId().equals(teamId)) {
            throw new BusinessException(ErrorCode.MATCH_NOT_FOUND);
        }
        Instant now = clock.instant();
        boolean kickedOff = !now.isBefore(match.startsAt());
        return views.detail(match,
                ballots.ballotMatchIdsOf(List.of(matchId), viewer).contains(matchId),
                ballots.ballotCounts(List.of(matchId)).getOrDefault(matchId, 0),
                kickedOff ? matches.snapshotsByMatches(List.of(matchId)).get(matchId) : null,
                now);
    }

    private static List<UUID> kickedOffIds(List<MatchDataValue> teamMatches, Instant now) {
        return teamMatches.stream()
                .filter(match -> !now.isBefore(match.startsAt()))
                .map(MatchDataValue::id)
                .toList();
    }
}
