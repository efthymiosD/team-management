package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RegistrationOrderService {

    private final StatsRepository stats;

    Map<UUID, Long> allocateMissing(UUID teamId, Collection<UUID> profilesInResultOrder) {
        Map<UUID, Long> orders = stats.registrationOrders(teamId);
        long next = orders.values().stream().mapToLong(Long::longValue).max().orElse(0L);
        Map<UUID, Long> added = new LinkedHashMap<>();
        for (UUID profileId : profilesInResultOrder) {
            if (!orders.containsKey(profileId)) {
                added.put(profileId, ++next);
            }
        }
        stats.insertRegistrationOrders(teamId, added);
        orders.putAll(added);
        return orders;
    }
}
