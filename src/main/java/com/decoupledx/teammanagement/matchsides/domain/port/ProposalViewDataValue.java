package com.decoupledx.teammanagement.matchsides.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProposalViewDataValue(UUID id, UUID matchId, String state, long revision, int generation, String seed,
        Instant kickoffAt, int requiredTeamSize, ProposalLineupDataValue lineup, List<ProposalPlayerViewDataValue> strengths,
        Long balanceScore, Long penaltyScore, UUID proposedBy, UUID adjustedBy, Instant adjustedAt, UUID finalizedBy,
        Instant finalizedAt) {

    public ProposalViewDataValue {
        strengths = List.copyOf(strengths);
    }
}
