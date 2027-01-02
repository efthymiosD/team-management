package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalGenerationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalPlayerViewDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalViewDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProposalViewsService {

    private static final String DRAFT = "DRAFT";
    private static final String FINALIZED = "FINALIZED";

    private final TeamApi teams;
    private final CurrentAccountApi accounts;
    private final boolean powerVisible;

    ProposalViewer viewer(UUID teamId, boolean mutation) {
        var team = teams.team(teamId);
        if (mutation && !team.viewerIsAdmin()) {
            throw new BusinessException(ErrorCode.NOT_TEAM_ADMIN);
        }
        UUID me = team.members().stream().filter(TeamMemberInfo::mine).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_TEAM_MEMBER)).profileId();
        Set<UUID> scope = powerVisible && team.viewerIsAdmin() ? team.members().stream()
                .map(TeamMemberInfo::profileId).collect(Collectors.toUnmodifiableSet()) : Set.of();
        return new ProposalViewer(me, accounts.isAdministrator(), scope);
    }

    ProposalViewDataValue view(ProposalViewer viewer, ProposalStateDataValue state, ProposalGenerationDataValue generation,
            List<ProposalStrengthDataValue> strengths) {
        var players = strengths.stream().sorted(Comparator.comparing(ProposalStrengthDataValue::profileId))
                .map(p -> new ProposalPlayerViewDataValue(p.profileId(), p.fullName(), p.votedAt(),
                p.preferredPositions(), viewer.canSeePower(p.profileId()) ? (int) Math.round(p.power()) : null)).toList();
        boolean showScores = players.stream().allMatch(player -> player.power() != null);
        // Totals are member-visible under the flag alone; per-player redaction
        // is untouched (the platform-admin bypass reaches totals through the
        // viewer, never through the admin power scope).
        boolean showTotals = powerVisible || viewer.platformAdmin();
        var rounded = strengths.stream().collect(Collectors.toMap(ProposalStrengthDataValue::profileId,
                p -> (int) Math.round(p.power())));
        var lineup = state.lineup();
        var score = state.evaluation().score();
        var forecast = state.evaluation().forecast();
        Integer benchTotal = showTotals && !lineup.bench().isEmpty() ? total(lineup.bench(), rounded) : null;
        return new ProposalViewDataValue(state.id(), state.matchId(), state.finalized() ? FINALIZED : DRAFT,
                state.version(), state.generation(), Long.toString(generation.seed()), generation.kickoffAt(),
                generation.requiredTeamSize(), lineup, players,
                showScores ? score.balanceScore().setScale(0, RoundingMode.HALF_UP).longValueExact() : null,
                showScores ? score.penaltyScore() : null,
                showTotals ? total(lineup.sideA(), rounded) : null,
                showTotals ? total(lineup.sideB(), rounded) : null,
                benchTotal,
                showScores ? score.powerImbalance() : null,
                showScores ? score.pairingPenalty() : null,
                showScores ? score.positionImbalance() : null,
                showScores ? score.sideRotation() : null,
                showScores ? forecast.aWins() : null,
                showScores ? forecast.draw() : null,
                showScores ? forecast.bWins() : null,
                generation.generatedAt() != null ? generation.generatedAt() : state.createdAt(),
                state.proposedBy(), state.adjustedBy(), state.adjustedAt(), state.finalizedBy(), state.finalizedAt());
    }

    /// Per-player rounding parity: the side total sums the ROUNDED powers —
    /// exactly the numbers the chips show, never a rounded sum of raw values.
    private static Integer total(List<UUID> side, Map<UUID, Integer> rounded) {
        return side.stream().mapToInt(id -> rounded.getOrDefault(id, 0)).sum();
    }
}
