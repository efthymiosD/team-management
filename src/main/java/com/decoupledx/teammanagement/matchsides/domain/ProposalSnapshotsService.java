package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalEvaluationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalGenerationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalInputsDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalPairDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRotationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowSelectionDataValue;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingProfileInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.CurrentRatingsInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProposalSnapshotsService {

    private final RankingRatingsApi ratings;
    private final PlayerProfileApi profiles;
    private final MatchApi matches;
    private final ReferenceBalancer balancer;
    private final Clock clock;

    Optional<ProposalInputsDataValue> capture(MatchBallotFreezeInfo match, long seed, ProposalOrigin origin) {
        var ids = match.roster().stream().map(MatchParticipantInfo::profileId).toList();
        return ratings.freshRatings(ids).map(pinned -> snapshot(match, seed, origin, pinned, ids));
    }

    private ProposalInputsDataValue snapshot(MatchBallotFreezeInfo match, long seed, ProposalOrigin origin,
            CurrentRatingsInfo pinned, List<UUID> ids) {
        Map<UUID, RatingProfileInfo> current = profilesById(pinned.ratings());
        var aliases = profiles.ratingAliases(ids.stream().filter(id -> !current.containsKey(id)).toList());
        var missing = aliases.values().stream().filter(id -> !current.containsKey(id)).distinct().toList();
        if (!missing.isEmpty()) {
            current.putAll(profilesById(profiles.ratingProfiles(missing)));
        }
        var strengths = match.roster().stream().map(p -> strength(p,
                current.get(aliases.getOrDefault(p.profileId(), p.profileId())))).toList();
        var history = history(match.teamId(), ids);
        return new ProposalInputsDataValue(match.matchId(), match.teamId(), match.cutoffAt(), clock.instant(),
                match.kickoffAt(), match.requiredTeamSize(), seed, ReferenceBalancer.VERSION, pinned.publication(), history, strengths,
                origin.name());
    }

    private ProposalHistoryDataValue history(UUID teamId, List<UUID> ids) {
        var frequencies = matches.actualSideHistory(teamId, ids);
        var pairs = frequencies.stream().filter(row -> row.teammateId() != null)
                .map(row -> new ProposalPairDataValue(row.profileId(), row.teammateId(), row.together())).toList();
        var rotations = frequencies.stream().filter(row -> row.teammateId() == null)
                .map(row -> new ProposalRotationDataValue(row.profileId(), row.onA(), row.onB())).toList();
        return new ProposalHistoryDataValue(pairs, rotations);
    }

    GeneratedProposal generate(ProposalInputsDataValue inputs, int generation, UUID actor, Instant now, long seed) {
        var selected = balancer.choose(inputs.strengths(), inputs.history(), seed);
        var evaluation = evaluate(inputs.publication().source().modelVersion(), selected, inputs.strengths());
        var snapshot = new ProposalGenerationDataValue(generation, seed, inputs.policyVersion(), inputs.publication(),
                inputs.kickoffAt(), inputs.requiredTeamSize(), now, actor, inputs.history(), selected.lineup(), evaluation);
        return new GeneratedProposal(snapshot, inputs.strengths());
    }

    ShadowSelectionDataValue shadowSelection(ProposalInputsDataValue inputs, ProposalGenerationDataValue reference) {
        var model = inputs.publication().source().modelVersion();
        var candidate = CandidateBalancer.choose(inputs.strengths(), inputs.history(), inputs.seed(),
                (a, b) -> profiles.forecast(model, a, b));
        return new ShadowSelectionDataValue(CandidateBalancer.VERSION, profiles.initialRating(),
                reference.original(), reference.evaluation(), candidate.lineup(), candidate.score());
    }

    ProposalEvaluationDataValue evaluate(String modelVersion, ScoredLineup scored, List<ProposalStrengthDataValue> strengths) {
        var estimates = strengths.stream().collect(
                Collectors.toMap(ProposalStrengthDataValue::profileId, ProposalStrengthDataValue::rating));
        var forecast = profiles.forecast(modelVersion, estimates(scored.lineup().sideA(), estimates),
                estimates(scored.lineup().sideB(), estimates));
        return new ProposalEvaluationDataValue(scored.score(), forecast);
    }

    private ProposalStrengthDataValue strength(MatchParticipantInfo player, RatingProfileInfo row) {
        var rating = row == null ? profiles.initialRating() : new RatingEstimateInfo(row.mean(), row.variance());
        return new ProposalStrengthDataValue(player.profileId(), row == null ? null : row.profileId(), player.fullName(), player.votedAt(),
                profiles.scoringPower(rating.mean()), rating, row == null || row.projection() == null,
                row == null ? List.of() : row.preferredPositions());
    }

    private static Map<UUID, RatingProfileInfo> profilesById(List<RatingProfileInfo> rows) {
        return rows.stream().collect(Collectors.toMap(RatingProfileInfo::profileId, Function.identity()));
    }

    private static List<RatingEstimateInfo> estimates(List<UUID> side, Map<UUID, RatingEstimateInfo> estimates) {
        return side.stream().map(estimates::get).toList();
    }
}
