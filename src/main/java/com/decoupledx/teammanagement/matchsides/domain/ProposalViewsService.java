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
        var score = state.evaluation().score();
        return new ProposalViewDataValue(state.id(), state.matchId(), state.finalized() ? FINALIZED : DRAFT,
                state.version(), state.generation(), Long.toString(generation.seed()), generation.kickoffAt(), generation.requiredTeamSize(),
                state.lineup(), players, showScores ? score.balanceScore().setScale(0, RoundingMode.HALF_UP).longValueExact() : null,
                showScores ? score.penaltyScore() : null, state.proposedBy(), state.adjustedBy(), state.adjustedAt(),
                state.finalizedBy(), state.finalizedAt());
    }
}
