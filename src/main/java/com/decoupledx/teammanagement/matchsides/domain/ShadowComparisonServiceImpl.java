package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalInputsDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowComparisonDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowComparisonService;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowPlayedForecastDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowSelectionDataValue;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ShadowComparisonServiceImpl implements ShadowComparisonService {

    private final ProposalViewsService views;
    private final ProposalRepository proposals;
    private final MatchApi matches;
    private final PlayerProfileApi profiles;

    @Override
    public ShadowComparisonDataValue compare(UUID teamId, UUID matchId) {
        views.viewer(teamId, true);
        var result = result(teamId, matchId);
        var observation = proposals.shadowObservation(teamId, matchId).orElse(null);
        var inputs = proposals.inputs(matchId).filter(row -> row.teamId().equals(teamId)).orElse(null);
        boolean manual = inputs != null && ProposalOrigin.MANUAL.name().equals(inputs.origin());
        var observedAt = observation == null ? null : observation.observedAt();
        var current = proposals.find(teamId, matchId).orElse(null);
        Boolean currentChanged = current == null || result == null ? null : changed(current.lineup(), result);
        var status = observation == null ? (manual ? ShadowStatus.MANUAL_ONLY : ShadowStatus.MISSING)
                : ShadowStatus.valueOf(observation.status());
        if (status != ShadowStatus.CAPTURED) {
            return new ShadowComparisonDataValue(status.name(), observedAt, manual ? inputs.capturedAt() : null,
                    null, null, null, null, result != null, null, null, currentChanged, false, null);
        }
        return compareCaptured(inputs, observation.selection(), result, currentChanged);
    }

    private ShadowComparisonDataValue compareCaptured(ProposalInputsDataValue inputs, ShadowSelectionDataValue selection,
            ResultInfo result, Boolean currentChanged) {
        var paired = result == null ? null : pairedForecast(inputs, selection, result);
        return new ShadowComparisonDataValue(ShadowStatus.CAPTURED.name(), inputs.capturedAt(), null, inputs.publication(),
                inputs.seed(), inputs.policyVersion(), selection, result != null,
                result == null ? null : changed(selection.reference(), result),
                result == null ? null : changed(selection.candidate(), result), currentChanged,
                result != null && paired == null, paired);
    }

    private ShadowPlayedForecastDataValue pairedForecast(ProposalInputsDataValue inputs,
            ShadowSelectionDataValue selection, ResultInfo result) {
        var priors = inputs.strengths().stream().collect(
                Collectors.toMap(ProposalStrengthDataValue::profileId, ProposalStrengthDataValue::rating));
        var a = priorsOn(result.sideA(), result.guestsA(), selection.guestDefault(), priors);
        var b = priorsOn(result.sideB(), result.guestsB(), selection.guestDefault(), priors);
        if (a == null || b == null) {
            return null;
        }
        // The policies differ in selection, not the forecast model. On the same played sides the forecast is shared.
        var forecast = profiles.forecast(inputs.publication().source().modelVersion(), a, b);
        int outcome = Integer.compare(result.scoreA(), result.scoreB());
        double expected = forecast.aWins() + 0.5 * forecast.draw();
        double brier = square(forecast.aWins() - (outcome > 0 ? 1 : 0))
                + square(forecast.draw() - (outcome == 0 ? 1 : 0))
                + square(forecast.bWins() - (outcome < 0 ? 1 : 0));
        return new ShadowPlayedForecastDataValue(forecast, outcome, square(expected - (outcome + 1) * 0.5), brier);
    }

    private List<RatingEstimateInfo> priorsOn(List<ResultParticipantInfo> named, long guests, RatingEstimateInfo guest,
            Map<UUID, RatingEstimateInfo> priors) {
        var ids = named.stream().map(ResultParticipantInfo::profileId).sorted().toList();
        List<RatingEstimateInfo> estimates = new ArrayList<>();
        for (UUID id : ids) {
            var prior = priors.get(id);
            if (prior == null) {
                return null;
            }
            estimates.add(prior);
        }
        for (long i = 0; i < guests; i++) {
            estimates.add(guest);
        }
        return estimates;
    }

    private ResultInfo result(UUID teamId, UUID matchId) {
        try {
            return matches.result(teamId, matchId);
        } catch (BusinessException failure) {
            if (failure.errorCode() == ErrorCode.RESULT_NOT_FOUND) {
                return null;
            }
            throw failure;
        }
    }

    private static boolean changed(ProposalLineupDataValue lineup, ResultInfo result) {
        return result.guestsA() != 0 || result.guestsB() != 0
                || !sameSide(lineup.sideA(), result.sideA()) || !sameSide(lineup.sideB(), result.sideB());
    }

    private static boolean sameSide(List<UUID> proposed, List<ResultParticipantInfo> actual) {
        return new HashSet<>(proposed).equals(actual.stream().map(ResultParticipantInfo::profileId).collect(Collectors.toSet()));
    }

    private static double square(double value) {
        return value * value;
    }
}
