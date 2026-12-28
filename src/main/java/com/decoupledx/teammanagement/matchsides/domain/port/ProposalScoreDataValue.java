package com.decoupledx.teammanagement.matchsides.domain.port;

import java.math.BigDecimal;

public record ProposalScoreDataValue(BigDecimal powerImbalance, long pairingPenalty, int positionImbalance,
        long sideRotation, long penaltyScore, BigDecimal balanceScore) {
}
