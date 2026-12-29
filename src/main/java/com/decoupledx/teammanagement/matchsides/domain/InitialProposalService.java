package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFrozen;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.matchsides.domain.port.AutomaticProposalService;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalInputsDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class InitialProposalService implements AutomaticProposalService {

    private final MatchBallotFreezeApi matches;
    private final MatchRatingFactsApi facts;
    private final ProposalRepository proposals;
    private final ProposalSnapshotsService snapshots;
    private final TransactionRunner tx;
    private final Clock clock;
    private final boolean proposalsEnabled;

    @Override
    public void ballotFrozen(MatchBallotFrozen event) {
        if (!proposalsEnabled) {
            return;
        }
        tx.run(() -> matches.frozenRoster(event.teamId(), event.matchId())
                .filter(ProposalEligibility::eligible)
                .filter(match -> timely(match, clock.instant()))
                .ifPresent(this::automaticallyCreate));
    }

    ProposalStateDataValue manuallyCreate(UUID teamId, UUID matchId, UUID actor) {
        if (!proposalsEnabled) {
            throw new BusinessException(ErrorCode.PROPOSALS_DISABLED);
        }
        // Result recording takes this guard before a Match row lock; initial capture follows that order.
        facts.lockRevision();
        if (!matches.lockProposalWindow(teamId, matchId)) {
            throw new BusinessException(ErrorCode.PROPOSAL_WINDOW_CLOSED);
        }
        var match = matches.frozenRoster(teamId, matchId).filter(ProposalEligibility::eligible)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROPOSAL_INPUTS_UNAVAILABLE));
        if (proposals.find(teamId, matchId).isPresent()) {
            throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
        }
        var inputs = proposals.inputs(matchId).orElseGet(() -> snapshots.capture(match, ProposalSeeds.next(-1),
                ProposalOrigin.MANUAL).orElseThrow(() -> new BusinessException(ErrorCode.RATINGS_NOT_CURRENT)));
        return create(inputs, actor, false);
    }

    private void automaticallyCreate(MatchBallotFreezeInfo match) {
        facts.lockRevision();
        if (!matches.lockProposalWindow(match.teamId(), match.matchId()) || !timely(match, clock.instant())
                || proposals.find(match.teamId(), match.matchId()).isPresent()
                || proposals.inputs(match.matchId()).isPresent()) {
            return;
        }
        snapshots.capture(match, ProposalSeeds.next(-1), ProposalOrigin.AUTOMATIC)
                .filter(inputs -> timely(match, inputs.capturedAt()) && clock.instant().isBefore(match.kickoffAt()))
                .ifPresent(inputs -> create(inputs, null, true));
    }

    private ProposalStateDataValue create(ProposalInputsDataValue inputs, UUID actor, boolean automatic) {
        var generated = snapshots.generate(inputs, 1, actor, writeTime(inputs, automatic), inputs.seed());
        var now = writeTime(inputs, automatic);
        var generation = generated.generation();
        var state = new ProposalStateDataValue(UUID.randomUUID(), inputs.teamId(), inputs.matchId(), 1, 0,
                actor, now, null, null, null, null, now, generation.original(), generation.evaluation());
        if (!proposals.insert(state)) {
            throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
        }
        writeTime(inputs, automatic);
        if (inputs.origin() != null) {
            proposals.insertInputs(inputs);
        }
        writeTime(inputs, automatic);
        proposals.insertGeneration(state.id(), generation, generated.strengths());
        writeTime(inputs, automatic);
        proposals.replaceLineup(state, generated.strengths());
        writeTime(inputs, automatic);
        return state;
    }

    private Instant writeTime(ProposalInputsDataValue inputs, boolean automatic) {
        Instant now = clock.instant();
        if (automatic && !now.isBefore(inputs.kickoffAt())) {
            throw new ProposalPublicationExpired();
        }
        return now.truncatedTo(ChronoUnit.MICROS);
    }

    private static boolean timely(MatchBallotFreezeInfo match, Instant now) {
        return ProposalEligibility.timely(match.cutoffAt(), match.kickoffAt(), now);
    }
}
