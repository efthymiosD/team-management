package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

final class ProposalLineups {

    private ProposalLineups() {
    }

    static ProposalLineupDataValue swap(ProposalLineupDataValue lineup, UUID a, UUID b) {
        int first = bucket(lineup, a);
        if (Objects.equals(a, b) || first == bucket(lineup, b)) {
            throw new BusinessException(ErrorCode.PROPOSAL_SWAP_INVALID);
        }
        return new ProposalLineupDataValue(swap(lineup.sideA(), a, b), swap(lineup.sideB(), a, b),
                swap(lineup.bench(), a, b));
    }

    private static int bucket(ProposalLineupDataValue lineup, UUID player) {
        if (player != null) {
            var groups = List.of(lineup.sideA(), lineup.sideB(), lineup.bench());
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(player)) {
                    return i;
                }
            }
        }
        throw new BusinessException(ErrorCode.PROPOSAL_SWAP_INVALID);
    }

    private static List<UUID> swap(List<UUID> side, UUID a, UUID b) {
        return side.stream().map(id -> id.equals(a) ? b : id.equals(b) ? a : id).toList();
    }
}
