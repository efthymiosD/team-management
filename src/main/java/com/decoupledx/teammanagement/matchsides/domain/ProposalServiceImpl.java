package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeApi;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalService;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalViewDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProposalServiceImpl implements ProposalService {

    private final MatchBallotFreezeApi matches;
    private final ProposalRepository proposals;
    private final ProposalViewsService views;
    private final ProposalSnapshotsService snapshots;
    private final ReferenceBalancer balancer;
    private final InitialProposalService initial;
    private final TransactionRunner tx;
    private final Clock clock;
    private final boolean proposalsEnabled;

    @Override
    public ProposalViewDataValue propose(UUID teamId, UUID matchId) {
        var viewer = views.viewer(teamId, true);
        return tx.run(() -> view(viewer, initial.manuallyCreate(teamId, matchId, viewer.profileId())));
    }

    @Override
    public ProposalViewDataValue proposal(UUID teamId, UUID matchId) {
        var viewer = views.viewer(teamId, false);
        return tx.run(() -> view(viewer, existing(teamId, matchId, false)));
    }

    @Override
    public ProposalViewDataValue regenerate(UUID teamId, UUID matchId, long revision) {
        var viewer = views.viewer(teamId, true);
        return tx.run(() -> {
            var prior = draft(teamId, matchId, revision);
            var inputs = proposals.inputs(matchId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.PROPOSAL_INPUTS_UNAVAILABLE));
            var previous = proposals.generation(prior);
            var now = writeTime();
            var generated = snapshots.generate(inputs, Math.incrementExact(prior.generation()),
                    viewer.profileId(), now, ProposalSeeds.next(previous.seed()));
            var generation = generated.generation();
            var state = new ProposalStateDataValue(prior.id(), teamId, matchId, generation.generation(),
                    Math.incrementExact(prior.version()), prior.proposedBy(), prior.createdAt(),
                    null, null, null, null, now, generation.original(), generation.evaluation());
            update(state, prior.version());
            proposals.insertGeneration(state.id(), generation, generated.strengths());
            proposals.replaceLineup(state, generated.strengths());
            proposals.deleteGeneration(prior.id(), prior.generation());
            return views.view(viewer, state, generation, generated.strengths());
        });
    }

    @Override
    public ProposalViewDataValue swap(UUID teamId, UUID matchId, long revision, UUID playerA, UUID playerB) {
        var viewer = views.viewer(teamId, true);
        return tx.run(() -> {
            var prior = draft(teamId, matchId, revision);
            var generation = proposals.generation(prior);
            var strengths = proposals.strengths(prior);
            var lineup = ProposalLineups.swap(prior.lineup(), playerA, playerB);
            var scored = new ScoredLineup(lineup, balancer.score(strengths, generation.history(), lineup));
            var evaluation = snapshots.evaluate(generation.publication().source().modelVersion(), scored, strengths);
            var now = writeTime();
            var adjusted = new ProposalStateDataValue(prior.id(), teamId, matchId, prior.generation(),
                    Math.incrementExact(prior.version()), prior.proposedBy(), prior.createdAt(), viewer.profileId(),
                    now, null, null, now, lineup, evaluation);
            update(adjusted, prior.version());
            proposals.replaceLineup(adjusted, strengths);
            return views.view(viewer, adjusted, generation, strengths);
        });
    }

    @Override
    public ProposalViewDataValue finalizeProposal(UUID teamId, UUID matchId, long revision) {
        var viewer = views.viewer(teamId, true);
        return tx.run(() -> {
            var prior = existing(teamId, matchId, false);
            if (!prior.finalized()) {
                throw new BusinessException(ErrorCode.PROPOSAL_FINALIZATION_RETIRED);
            }
            requireRevision(prior, revision);
            return view(viewer, prior);
        });
    }

    private ProposalViewDataValue view(ProposalViewer viewer, ProposalStateDataValue state) {
        return views.view(viewer, state, proposals.generation(state), proposals.strengths(state));
    }

    private ProposalStateDataValue existing(UUID teamId, UUID matchId, boolean write) {
        if (proposals.lock(teamId, matchId, write)) {
            return proposals.find(teamId, matchId).orElseThrow();
        }
        throw new BusinessException(ErrorCode.PROPOSAL_NOT_FOUND);
    }

    private ProposalStateDataValue draft(UUID teamId, UUID matchId, long revision) {
        if (!proposalsEnabled) {
            throw new BusinessException(ErrorCode.PROPOSALS_DISABLED);
        }
        if (!matches.lockProposalWindow(teamId, matchId)) {
            throw new BusinessException(ErrorCode.PROPOSAL_WINDOW_CLOSED);
        }
        var state = existing(teamId, matchId, true);
        if (state.finalized()) {
            throw new BusinessException(ErrorCode.PROPOSAL_ALREADY_FINALIZED);
        }
        requireRevision(state, revision);
        if (matches.frozenRoster(teamId, matchId).filter(ProposalEligibility::eligible).isEmpty()) {
            throw new BusinessException(ErrorCode.PROPOSAL_INPUTS_UNAVAILABLE);
        }
        return state;
    }

    private static void requireRevision(ProposalStateDataValue state, long revision) {
        if (state.version() != revision) {
            throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
        }
    }

    private void update(ProposalStateDataValue state, long expectedVersion) {
        if (!proposals.update(state, expectedVersion)) {
            throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
        }
    }

    private Instant writeTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
