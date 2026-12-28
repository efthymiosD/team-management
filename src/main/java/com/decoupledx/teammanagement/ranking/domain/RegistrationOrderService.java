package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RegistrationOrderService {

    private final StatsRepository stats;

    void seedHistorical(UUID teamId, List<HistoricalRegistrationDataValue> roster) {
        Map<UUID, Long> orders = stats.registrationOrders(teamId);
        Map<Long, UUID> byOrder = new LinkedHashMap<>();
        orders.forEach((id, order) -> byOrder.put(order, id));
        for (var player : roster) {
            long priorOrder = orders.getOrDefault(player.profileId(), player.order());
            UUID priorProfile = byOrder.getOrDefault(player.order(), player.profileId());
            if (priorOrder != player.order() || !priorProfile.equals(player.profileId())) {
                throw new BusinessException(ErrorCode.LEGACY_IMPORT_CONFLICT);
            }
        }
        stats.seedHistoricalRegistrations(teamId, roster);
    }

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
