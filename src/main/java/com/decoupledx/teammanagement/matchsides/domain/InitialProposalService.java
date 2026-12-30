package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotCloseApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotCloseInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.matchsides.domain.port.AutomaticProposalService;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalInputsDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowObservationDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class InitialProposalService implements AutomaticProposalService {

    private final MatchBallotCloseApi matches;
    private final MatchRatingFactsApi facts;
    private final ProposalRepository proposals;
    private final ProposalSnapshotsService snapshots;
    private final TransactionRunner tx;
    private final Clock clock;
    private final boolean proposalsEnabled;

    @Override
    public void ballotClosed(MatchBallotClosed event) {
        tx.run(() -> {
            var close = matches.closeRecord(event.teamId(), event.matchId());
            if (close.isEmpty() || !close.get().closedAt().equals(event.occurredAt())) {
                // No capture yet, or the close record moved on (a re-close
                // replaced it) — this event is stale, never reprocessed.
                return null;
            }
            var existingInputs = proposals.inputs(event.matchId());
            if (existingInputs.isPresent()) {
                // The SAME close (redelivery) is a no-op; a LATER close
                // (a fill-in re-close or a roster replacement) regenerates
                // the current proposal from the new capture — the first
                // qualifying shadow evidence is never rewritten.
                if (existingInputs.get().cutoffAt().equals(event.occurredAt())) {
                    return null;
                }
                if (ProposalEligibility.eligible(close.get())) {
                    regenerate(close.get());
                }
                return null;
            }
            close.filter(ProposalEligibility::eligible).ifPresent(this::automaticallyCreate);
            return null;
        });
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
        var match = matches.closeRecord(teamId, matchId).filter(ProposalEligibility::eligible)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROPOSAL_INPUTS_UNAVAILABLE));
        if (proposals.find(teamId, matchId).isPresent()) {
            throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
        }
        var inputs = proposals.inputs(matchId).orElseGet(() -> snapshots.capture(match, ProposalSeeds.next(-1),
                ProposalOrigin.MANUAL).orElseThrow(() -> new BusinessException(ErrorCode.RATINGS_NOT_CURRENT)));
        return create(inputs, actor, false);
    }

    private void automaticallyCreate(MatchBallotCloseInfo match) {
        facts.lockRevision();
        boolean open = matches.lockProposalWindow(match.teamId(), match.matchId());
        if (proposals.shadowObservation(match.teamId(), match.matchId()).isPresent()) {
            return;
        }
        if (!proposalsEnabled) {
            skip(match, ShadowStatus.DISABLED);
        } else if (!timely(match, match.closedAt()) || !timely(match, clock.instant())) {
            skip(match, ShadowStatus.LATE);
        } else if (open && proposals.find(match.teamId(), match.matchId()).isEmpty()
                && proposals.inputs(match.matchId()).isEmpty()) {
            captureAutomatically(match);
        }
    }

    /// The re-close regeneration: a NEW capture (new seed, capturedAt, squad)
    /// replaces the current proposal's inputs and lineup as the NEXT
    /// generation — the prior generation evidence and the shadow observations
    /// stay untouched (BV-084 provenance).
    private void regenerate(MatchBallotCloseInfo match) {
        if (!proposalsEnabled) {
            return;
        }
        facts.lockRevision();
        if (!matches.lockProposalWindow(match.teamId(), match.matchId())) {
            return;
        }
        var existing = proposals.find(match.teamId(), match.matchId()).orElse(null);
        if (existing == null || !clock.instant().isBefore(match.kickoffAt())
                || !timely(match, clock.instant())) {
            return;
        }
        var capture = snapshots.capture(match, ProposalSeeds.next(-1), ProposalOrigin.AUTOMATIC)
                .orElse(null);
        if (capture == null || capture.capturedAt().isBefore(match.closedAt())
                || !timely(match, capture.capturedAt())) {
            return;
        }
        int nextGeneration = existing.generation() + 1;
        var generated = snapshots.generate(capture, nextGeneration, null,
                writeTime(capture, true), capture.seed());
        var generation = generated.generation();
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var state = new ProposalStateDataValue(existing.id(), match.teamId(), match.matchId(),
                generation.generation(), existing.version() + 1, existing.proposedBy(),
                existing.createdAt(), null, null, null, null, now, generation.original(),
                generation.evaluation());
        if (!proposals.update(state, existing.version())) {
            return;
        }
        proposals.insertInputs(capture);
        proposals.insertGeneration(state.id(), generation, generated.strengths());
        proposals.replaceLineup(state, generated.strengths());
    }

    private void captureAutomatically(MatchBallotCloseInfo match) {
        var capture = snapshots.capture(match, ProposalSeeds.next(-1), ProposalOrigin.AUTOMATIC);
        if (capture.isEmpty()) {
            skip(match, ShadowStatus.STALE);
        } else if (capture.get().capturedAt().isBefore(match.closedAt())
                || !timely(match, capture.get().capturedAt()) || !clock.instant().isBefore(match.kickoffAt())) {
            skip(match, ShadowStatus.LATE);
        } else {
            create(capture.get(), null, true);
        }
    }

    private void skip(MatchBallotCloseInfo match, ShadowStatus status) {
        proposals.insertShadowObservation(match.teamId(), match.matchId(),
                new ShadowObservationDataValue(status.name(), clock.instant(), null));
    }

    private ProposalStateDataValue create(ProposalInputsDataValue inputs, UUID actor, boolean automatic) {
        var generated = snapshots.generate(inputs, 1, actor, writeTime(inputs, automatic), inputs.seed());
        var generation = generated.generation();
        if (automatic) {
            var selection = snapshots.shadowSelection(inputs, generation);
            writeTime(inputs, true);
            proposals.insertShadowObservation(inputs.teamId(), inputs.matchId(),
                    new ShadowObservationDataValue(ShadowStatus.CAPTURED.name(), inputs.capturedAt(), selection));
        }
        var now = writeTime(inputs, automatic);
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

    private static boolean timely(MatchBallotCloseInfo match, Instant now) {
        return ProposalEligibility.timely(match.closedAt(), match.kickoffAt(), now);
    }
}
