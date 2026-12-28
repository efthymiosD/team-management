package com.decoupledx.teammanagement.matchsides.domain;

import java.util.Set;
import java.util.UUID;

record ProposalViewer(UUID profileId, boolean platformAdmin, Set<UUID> localPowerScope) {

    boolean canSeePower(UUID player) {
        return platformAdmin || localPowerScope.contains(player);
    }
}
