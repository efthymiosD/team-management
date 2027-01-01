package com.decoupledx.teammanagement.matchsides.domain.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/// The proposal view: `totalPowerA/B/Bench` are member-visible server-computed
/// side totals from the RAW strengths (per-player redaction is separate);
/// the balance-details fields and win probabilities ride the same gate as
/// `balanceScore`/`penaltyScore` (all players' powers visible); `generatedAt`
/// is the capture instant for the admin caption (state.createdAt fallback).
public record ProposalViewDataValue(UUID id, UUID matchId, String state, long revision, int generation, String seed,
        Instant kickoffAt, int requiredTeamSize, ProposalLineupDataValue lineup, List<ProposalPlayerViewDataValue> strengths,
        Long balanceScore, Long penaltyScore, Integer totalPowerA, Integer totalPowerB, Integer totalPowerBench,
        BigDecimal powerImbalance, Long pairingPenalty, Integer positionImbalance, Long sideRotation,
        Double aWins, Double draw, Double bWins, Instant generatedAt, UUID proposedBy, UUID adjustedBy,
        Instant adjustedAt, UUID finalizedBy, Instant finalizedAt) {

    public ProposalViewDataValue {
        strengths = List.copyOf(strengths);
    }
}
