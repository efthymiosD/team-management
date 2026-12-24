package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchWithTeamInfo;
import com.decoupledx.teammanagement.match.adapter.api.MyMatchesInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamDirectoryInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MatchQueryServiceImpl implements MatchQueryService {

    private final MatchPermissionsService permissions;
    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchResultRepository results;
    private final MatchViewsService views;
    private final Clock clock;
    private final KickOffSlotRules kickOffSlots;

    @Override
    public List<MatchInfo> list(UUID teamId) {
        UUID viewer = permissions.requireMatchMember(teamId);
        List<MatchDataValue> teamMatches = matches.findByTeam(teamId);
        if (teamMatches.isEmpty()) {
            return List.of();
        }
        List<UUID> matchIds = teamMatches.stream().map(MatchDataValue::id).toList();
        Instant now = clock.instant();
        List<UUID> kickedOff = kickedOffIds(teamMatches, now);
        finalizeUnlocked(teamMatches, kickedOff, now);
        return views.list(teamMatches,
                ballots.ballotCounts(matchIds),
                ballots.ballotMatchIdsOf(matchIds, viewer),
                matches.snapshotsByMatches(kickedOff),
                now);
    }

    @Override
    public List<MatchResultDataValue> resultsForTeam(UUID teamId) {
        return results.findByTeam(teamId);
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
        if (kickedOff && match.lockedAt() == null) {
            // The first access at/after kick-off finalizes lazily; the
            // snapshot rows are persisted by the time this returns (winner or
            // loser alike), so the view below reads them.
            matches.finalizeKickOff(matchId, now);
        }
        return views.detail(match,
                ballots.ballotMatchIdsOf(List.of(matchId), viewer).contains(matchId),
                ballots.ballotCounts(List.of(matchId)).getOrDefault(matchId, 0),
                kickedOff ? matches.snapshotsByMatches(List.of(matchId)).get(matchId) : null,
                now);
    }

    @Override
    public MyMatchesInfo listMyMatches(List<UUID> teamIds) {
        // The caller's CURRENT teams (removed excluded by
        // construction); the optional filter is intersected — unknown or
        // foreign ids are ignored, never a 404.
        List<TeamDirectoryInfo> directory = permissions.myTeamsDirectory();
        if (directory.isEmpty()) {
            return new MyMatchesInfo(List.of(), 0, null);
        }
        Set<UUID> myTeamIds = directory.stream().map(TeamDirectoryInfo::teamId)
                .collect(Collectors.toSet());
        List<UUID> effective = teamIds == null
                ? List.copyOf(myTeamIds)
                : teamIds.stream().filter(myTeamIds::contains).distinct().toList();
        if (effective.isEmpty()) {
            return new MyMatchesInfo(List.of(), 0, null);
        }
        Instant now = clock.instant();
        List<MatchDataValue> myMatches = matches.findByTeams(effective);
        if (myMatches.isEmpty()) {
            return new MyMatchesInfo(List.of(), 0, null);
        }
        List<UUID> matchIds = myMatches.stream().map(MatchDataValue::id).toList();
        List<UUID> kickedOff = kickedOffIds(myMatches, now);
        finalizeUnlocked(myMatches, kickedOff, now);
        Map<UUID, Integer> ballotCounts = ballots.ballotCounts(matchIds);
        // The viewer's profile id rides the directory (same on every entry).
        UUID myProfileId = directory.get(0).profileId();
        Set<UUID> myBallotMatchIds = ballots.ballotMatchIdsOf(matchIds, myProfileId);
        Map<UUID, List<MatchParticipantDataValue>> snapshots = matches.snapshotsByMatches(kickedOff);
        Map<UUID, TeamDirectoryInfo> teamsById = directory.stream()
                .collect(Collectors.toMap(TeamDirectoryInfo::teamId, Function.identity(),
                        (a, b) -> a, LinkedHashMap::new));
        List<MatchWithTeamInfo> rows = myMatches.stream()
                .map(match -> withTeam(match, teamsById.get(match.teamId()), myBallotMatchIds,
                        ballotCounts, snapshots, now))
                .toList();
        int needsMyVote = (int) rows.stream()
                .filter(row -> row.match().votingOpen() && !row.match().myBallot())
                .count();
        // Hero = the earliest kick-off among NON-STARTED matches (sorted asc —
        // the first future row); null when every match has kicked off.
        MatchWithTeamInfo hero = rows.stream()
                .filter(row -> now.isBefore(row.match().startsAt()))
                .findFirst().orElse(null);
        return new MyMatchesInfo(rows, needsMyVote, hero);
    }

    private MatchWithTeamInfo withTeam(MatchDataValue match, TeamDirectoryInfo team,
            Set<UUID> myBallotMatchIds, Map<UUID, Integer> ballotCounts,
            Map<UUID, List<MatchParticipantDataValue>> snapshots, Instant now) {
        boolean kickedOff = !now.isBefore(match.startsAt());
        MatchInfo info = views.detail(match,
                myBallotMatchIds.contains(match.id()),
                ballotCounts.getOrDefault(match.id(), 0),
                kickedOff ? snapshots.get(match.id()) : null,
                now);
        return new MatchWithTeamInfo(info, team.teamId(), team.name(), team.logoPath(),
                team.admin(), match.closesPreset());
    }

    @Override
    public List<String> remainingSlots(UUID teamId, String date) {
        permissions.requireMatchMember(teamId);
        LocalDate day;
        try {
            day = LocalDate.parse(date);
        } catch (Exception missingOrMalformed) {
            // Absent/unparseable date → 400 VALIDATION_FAILED.
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        // Shared with the webui's server-side initial render.
        return kickOffSlots.remainingSlots(day, clock.instant()).stream()
                .map(LocalTime::toString)
                .toList();
    }

    /** Kicked-off but not-yet-locked matches finalize on this access. */
    private void finalizeUnlocked(List<MatchDataValue> teamMatches, List<UUID> kickedOff,
            Instant now) {
        Set<UUID> unlocked = teamMatches.stream()
                .filter(match -> match.lockedAt() == null)
                .map(MatchDataValue::id)
                .collect(Collectors.toSet());
        for (UUID matchId : kickedOff) {
            if (unlocked.contains(matchId)) {
                matches.finalizeKickOff(matchId, now);
            }
        }
    }

    private static List<UUID> kickedOffIds(List<MatchDataValue> teamMatches, Instant now) {
        return teamMatches.stream()
                .filter(match -> !now.isBefore(match.startsAt()))
                .map(MatchDataValue::id)
                .toList();
    }
}
