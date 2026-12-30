package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.adapter.config.MatchVenueProperties;
import com.decoupledx.teammanagement.match.domain.KickOffSlotRules;
import com.decoupledx.teammanagement.match.domain.MatchBallotSettings;
import com.decoupledx.teammanagement.match.domain.MatchDurationRules;
import com.decoupledx.teammanagement.match.domain.ResultSide;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.ResultRecordingService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * Facade over the match module's use-case and query ports — the bean other
 * modules (incl. the webui) use for this module.
 */
@RequiredArgsConstructor
class MatchApiImpl implements MatchApi {

    private final MatchCreationService matchCreation;
    private final MatchQueryService matchQuery;
    private final MatchBallotService matchBallots;
    private final MatchAdministrationService matchAdministration;
    private final KickOffSlotRules kickOffSlots;
    private final MatchDurationRules durationRules;
    private final MatchVenueProperties venue;
    private final ResultRecordingService results;
    private final MatchBallotSettings ballotSettings;

    @Override
    public MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            Integer durationMinutes) {
        return matchCreation.create(teamId, startsAt, closesPreset, label, durationMinutes);
    }

    @Override
    public List<Integer> durationPresets() {
        return durationRules.presets();
    }

    @Override
    public List<Integer> ballotPresets() {
        return ballotSettings.presets();
    }

    @Override
    public List<Integer> reservedBallotPresets() {
        return ballotSettings.reservedPresets();
    }

    @Override
    public List<MatchInfo> list(UUID teamId) {
        return matchQuery.list(teamId);
    }

    @Override
    public MatchInfo detail(UUID teamId, UUID matchId) {
        return matchQuery.detail(teamId, matchId);
    }

    @Override
    public ResultInfo recordResult(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB, int guestsA, int guestsB) {
        return view(results.record(teamId, matchId, scoreA, scoreB, sideA, sideB, guestsA, guestsB));
    }

    @Override
    public ResultInfo editResult(UUID teamId, UUID matchId, int scoreA, int scoreB, long version) {
        return view(results.edit(teamId, matchId, scoreA, scoreB, version));
    }

    @Override
    public void deleteResult(UUID teamId, UUID matchId) {
        view(results.delete(teamId, matchId));
    }

    @Override
    public ResultInfo result(UUID teamId, UUID matchId) {
        return view(results.byMatch(teamId, matchId));
    }

    @Override
    public List<ResultInfo> resultsForTeam(UUID teamId) {
        return matchQuery.resultsForTeam(teamId).stream().map(this::view).toList();
    }

    @Override
    public List<ActualSideFrequencyInfo> actualSideHistory(UUID teamId, List<UUID> profileIds) {
        return matchQuery.actualSideHistory(teamId, profileIds).stream()
                .map(row -> new ActualSideFrequencyInfo(row.profileId(), row.teammateId(),
                        row.together(), row.onA(), row.onB()))
                .toList();
    }

    @Override
    public List<PlayerSeasonResultsInfo> playerSeasonResults(UUID teamId, UUID profileId) {
        return matchQuery.playerSeasonResults(teamId, profileId).stream()
                .map(row -> new PlayerSeasonResultsInfo(row.seasonId(), row.played(), row.wins(), row.draws()))
                .toList();
    }

    @Override
    public Map<UUID, ResultInfo> resultsForMatches(List<UUID> matchIds) {
        return matchQuery.resultsForMatches(matchIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        entry -> view(entry.getValue())));
    }

    private ResultInfo view(MatchResultDataValue result) {
        List<ResultParticipantInfo> sideA = result.sides().stream()
                .filter(side -> side.side() == ResultSide.A)
                .map(side -> new ResultParticipantInfo(side.profileId(), side.fullName()))
                .toList();
        List<ResultParticipantInfo> sideB = result.sides().stream()
                .filter(side -> side.side() == ResultSide.B)
                .map(side -> new ResultParticipantInfo(side.profileId(), side.fullName()))
                .toList();
        return new ResultInfo(result.id(), result.matchId(), result.seasonId(), result.scoreA(),
                result.scoreB(), sideA, sideB, result.version(), result.guestsA(), result.guestsB(),
                sideA.size() + result.guestsA(), sideB.size() + result.guestsB());
    }

    @Override
    public MyMatchesInfo listMyMatches(List<UUID> teamIds) {
        return matchQuery.listMyMatches(teamIds);
    }

    @Override
    public MatchInfo optIn(UUID teamId, UUID matchId) {
        return matchBallots.optIn(teamId, matchId);
    }

    @Override
    public void optOut(UUID teamId, UUID matchId) {
        matchBallots.optOut(teamId, matchId);
    }

    @Override
    public MatchInfo confirm(UUID teamId, UUID matchId, List<UUID> additionalMembers,
            Integer guests) {
        return matchAdministration.confirm(teamId, matchId, additionalMembers, guests);
    }

    @Override
    public MatchInfo cancel(UUID teamId, UUID matchId) {
        return matchAdministration.cancel(teamId, matchId);
    }

    @Override
    public MatchInfo replaceRosterMember(UUID teamId, UUID matchId, UUID outProfileId,
            UUID inProfileId) {
        return matchAdministration.replaceRosterMember(teamId, matchId, outProfileId, inProfileId);
    }

    @Override
    public KickOffSlotInfo kickOffSlots() {
        return new KickOffSlotInfo(kickOffSlots.slotTimes(), kickOffSlots.zone().getId(),
                venue.slotDaysAhead());
    }

    @Override
    public List<String> remainingKickOffSlots(UUID teamId, String date) {
        return matchQuery.remainingSlots(teamId, date);
    }
}
