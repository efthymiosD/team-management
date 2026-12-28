package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalService;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalViewDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProposalServiceImpl implements ProposalService {

    private static final int FIVE_A_SIDE = 10;
    private static final int SIX_A_SIDE = 12;
    private static final int MIN_ROSTER = 2;
    private static final int MAX_ROSTER = 16;
    private static final long SEED_BOUND = 1L << 48;

    private final MatchApi matches;
    private final ProposalRepository proposals;
    private final ProposalViewsService views;
    private final ProposalSnapshotsService snapshots;
    private final ReferenceBalancer balancer;
    private final TransactionRunner tx;
    private final Clock clock;

    @Override
    public ProposalViewDataValue propose(UUID teamId, UUID matchId) {
        var viewer = views.viewer(teamId, true);
        // Match owns lazy kickoff: finish that operation before taking rating or proposal guards.
        MatchInfo match = matches.detail(teamId, matchId);
        validateRoster(match);
        var roster = match.participants().stream().map(p -> new RosterPlayer(p.profileId(), p.fullName(), p.votedAt())).toList();
        return tx.run(() -> {
            if (proposals.find(teamId, matchId).isPresent()) {
                throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
            }
            var now = writeTime();
            var generated = snapshots.generate(teamId, match.startsAt(), match.requiredTeamSize(), 1,
                    viewer.profileId(), now, nextSeed(-1), roster);
            var generation = generated.generation();
            var state = new ProposalStateDataValue(UUID.randomUUID(), teamId, matchId, 1, 0,
                    viewer.profileId(), now, null, null, null, null, now, generation.original(), generation.evaluation());
            if (!proposals.insert(state)) {
                throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
            }
            return persistGeneration(viewer, state, generated);
        });
    }

    @Override
    public ProposalViewDataValue proposal(UUID teamId, UUID matchId) {
        var viewer = views.viewer(teamId, false);
        return view(viewer, existing(teamId, matchId));
    }

    @Override
    public ProposalViewDataValue regenerate(UUID teamId, UUID matchId) {
        var viewer = views.viewer(teamId, true);
        var prior = draft(teamId, matchId);
        var previous = proposals.generation(prior);
        List<RosterPlayer> roster = proposals.strengths(prior).stream()
                .map(p -> new RosterPlayer(p.profileId(), p.fullName(), p.votedAt())).toList();
        return tx.run(() -> {
            var now = writeTime();
            var generated = snapshots.generate(teamId, previous.kickoffAt(), previous.requiredTeamSize(),
                    Math.incrementExact(prior.generation()), viewer.profileId(), now, nextSeed(previous.seed()), roster);
            var generation = generated.generation();
            var state = new ProposalStateDataValue(prior.id(), teamId, matchId, generation.generation(), prior.version() + 1,
                    prior.proposedBy(), prior.createdAt(), null, null, null, null, now, generation.original(),
                    generation.evaluation());
            update(state, prior.version());
            return persistGeneration(viewer, state, generated);
        });
    }

    @Override
    public ProposalViewDataValue swap(UUID teamId, UUID matchId, UUID playerA, UUID playerB) {
        var viewer = views.viewer(teamId, true);
        var prior = draft(teamId, matchId);
        var generation = proposals.generation(prior);
        var strengths = proposals.strengths(prior);
        var lineup = ProposalLineups.swap(prior.lineup(), playerA, playerB);
        var scored = new ScoredLineup(lineup, balancer.score(strengths, generation.history(), lineup));
        var evaluation = snapshots.evaluate(generation.publication().source().modelVersion(), scored, strengths);
        var now = writeTime();
        var adjusted = new ProposalStateDataValue(prior.id(), teamId, matchId, prior.generation(), prior.version() + 1,
                prior.proposedBy(), prior.createdAt(), viewer.profileId(), now, null, null, now, lineup, evaluation);
        return tx.run(() -> {
            update(adjusted, prior.version());
            proposals.replaceLineup(adjusted, strengths);
            return views.view(viewer, adjusted, generation, strengths);
        });
    }

    @Override
    public ProposalViewDataValue finalizeProposal(UUID teamId, UUID matchId) {
        var viewer = views.viewer(teamId, true);
        var prior = existing(teamId, matchId);
        if (prior.finalized()) {
            return view(viewer, prior);
        }
        var now = writeTime();
        var finished = new ProposalStateDataValue(prior.id(), teamId, matchId, prior.generation(), prior.version() + 1,
                prior.proposedBy(), prior.createdAt(), prior.adjustedBy(), prior.adjustedAt(), viewer.profileId(),
                now, now, prior.lineup(), prior.evaluation());
        return tx.run(() -> {
            if (!proposals.update(finished, prior.version())) {
                var winner = existing(teamId, matchId);
                if (winner.finalized() && winner.version() == finished.version()) {
                    return view(viewer, winner);
                }
                throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
            }
            var strengths = proposals.strengths(finished);
            proposals.insertHistory(finished, strengths);
            return views.view(viewer, finished, proposals.generation(finished), strengths);
        });
    }

    private ProposalViewDataValue persistGeneration(ProposalViewer viewer, ProposalStateDataValue state,
            GeneratedProposal generated) {
        proposals.insertGeneration(state.id(), generated.generation(), generated.strengths());
        proposals.replaceLineup(state, generated.strengths());
        return views.view(viewer, state, generated.generation(), generated.strengths());
    }

    private ProposalViewDataValue view(ProposalViewer viewer, ProposalStateDataValue state) {
        return views.view(viewer, state, proposals.generation(state), proposals.strengths(state));
    }

    private ProposalStateDataValue existing(UUID teamId, UUID matchId) {
        return proposals.find(teamId, matchId).orElseThrow(() -> new BusinessException(ErrorCode.PROPOSAL_NOT_FOUND));
    }

    private ProposalStateDataValue draft(UUID teamId, UUID matchId) {
        var state = existing(teamId, matchId);
        if (state.finalized()) {
            throw new BusinessException(ErrorCode.PROPOSAL_ALREADY_FINALIZED);
        }
        return state;
    }

    private void update(ProposalStateDataValue state, long expectedVersion) {
        if (!proposals.update(state, expectedVersion)) {
            throw new BusinessException(ErrorCode.PROPOSAL_EDIT_CONFLICT);
        }
    }

    private Instant writeTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static void validateRoster(MatchInfo match) {
        if (match.participants() == null) {
            throw new BusinessException(ErrorCode.MATCH_KICKED_OFF);
        }
        if (match.requiredTeamSize() != FIVE_A_SIDE && match.requiredTeamSize() != SIX_A_SIDE) {
            throw new BusinessException(ErrorCode.PROPOSAL_UNSUPPORTED_SIZE);
        }
        if (match.participants().size() < MIN_ROSTER) {
            throw new BusinessException(ErrorCode.PROPOSAL_ROSTER_TOO_SMALL);
        }
        if (match.participants().size() > MAX_ROSTER) {
            throw new BusinessException(ErrorCode.PROPOSAL_ROSTER_TOO_LARGE);
        }
    }

    private static long nextSeed(long previous) {
        long seed;
        do {
            seed = ThreadLocalRandom.current().nextLong(SEED_BOUND);
        } while (seed == previous);
        return seed;
    }
}
