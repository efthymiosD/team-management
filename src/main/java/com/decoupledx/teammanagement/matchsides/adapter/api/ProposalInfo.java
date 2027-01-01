package com.decoupledx.teammanagement.matchsides.adapter.api;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalViewDataValue;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProposalInfo(UUID id, UUID matchId, String state, long revision, int generation, String seed,
        Instant kickoffAt, int requiredTeamSize, List<UUID> sideA, List<UUID> sideB, List<UUID> bench,
        List<ProposalPlayerInfo> strengths, Long balanceScore, Long penaltyScore, Integer totalPowerA,
        Integer totalPowerB, Integer totalPowerBench, BigDecimal powerImbalance, Long pairingPenalty,
        Integer positionImbalance, Long sideRotation, Double aWins, Double draw, Double bWins, Instant generatedAt,
        UUID proposedBy, boolean adjusted, UUID adjustedBy, Instant adjustedAt, UUID finalizedBy, Instant finalizedAt) {

    public ProposalInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
        bench = List.copyOf(bench);
        strengths = List.copyOf(strengths);
    }

    public static ProposalInfo from(ProposalViewDataValue view) {
        var players = view.strengths().stream().map(p -> new ProposalPlayerInfo(
                p.profileId(), p.fullName(), p.votedAt(), p.preferredPositions(), p.power())).toList();
        return new ProposalInfo(view.id(), view.matchId(), view.state(), view.revision(), view.generation(), view.seed(),
                view.kickoffAt(), view.requiredTeamSize(), view.lineup().sideA(), view.lineup().sideB(), view.lineup().bench(),
                players, view.balanceScore(), view.penaltyScore(), view.totalPowerA(), view.totalPowerB(),
                view.totalPowerBench(), view.powerImbalance(), view.pairingPenalty(), view.positionImbalance(),
                view.sideRotation(), view.aWins(), view.draw(), view.bWins(), view.generatedAt(), view.proposedBy(),
                view.adjustedBy() != null, view.adjustedBy(), view.adjustedAt(), view.finalizedBy(), view.finalizedAt());
    }
}
