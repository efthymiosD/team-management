package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalEvaluationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalGenerationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingProfileInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProposalSnapshotsService {

    private final RankingRatingsApi ratings;
    private final PlayerProfileApi profiles;
    private final ProposalRepository proposals;
    private final ReferenceBalancer balancer;

    GeneratedProposal generate(UUID teamId, Instant kickoffAt, int requiredTeamSize, int generation,
            UUID actor, Instant now, long seed, List<RosterPlayer> roster) {
        var ids = roster.stream().map(RosterPlayer::profileId).toList();
        var pinned = ratings.currentRatings(ids);
        Map<UUID, RatingProfileInfo> current = profilesById(pinned.ratings());
        var aliases = profiles.ratingAliases(ids.stream().filter(id -> !current.containsKey(id)).toList());
        var missing = aliases.values().stream().filter(id -> !current.containsKey(id)).distinct().toList();
        if (!missing.isEmpty()) {
            current.putAll(profilesById(profiles.ratingProfiles(missing)));
        }
        var strengths = roster.stream().map(p -> strength(p,
                current.get(aliases.getOrDefault(p.profileId(), p.profileId())))).toList();
        var history = proposals.history(teamId, ids);
        var selected = balancer.choose(strengths, history, seed);
        var evaluation = evaluate(pinned.publication().source().modelVersion(), selected, strengths);
        var snapshot = new ProposalGenerationDataValue(generation, seed, ReferenceBalancer.VERSION, pinned.publication(),
                kickoffAt, requiredTeamSize, now, actor, history, selected.lineup(), evaluation);
        return new GeneratedProposal(snapshot, strengths);
    }

    ProposalEvaluationDataValue evaluate(String modelVersion, ScoredLineup scored, List<ProposalStrengthDataValue> strengths) {
        var estimates = strengths.stream().collect(
                Collectors.toMap(ProposalStrengthDataValue::profileId, ProposalStrengthDataValue::rating));
        var forecast = profiles.forecast(modelVersion, estimates(scored.lineup().sideA(), estimates),
                estimates(scored.lineup().sideB(), estimates));
        return new ProposalEvaluationDataValue(scored.score(), forecast);
    }

    private ProposalStrengthDataValue strength(RosterPlayer player, RatingProfileInfo row) {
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
