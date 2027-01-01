package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RegistrationOrderService {

    private final StatsRepository stats;

    /// The seed roster for a batch import (FEAT-003): the resolved players in
    /// FIRST-APPEARANCE order, keeping every existing registration order and
    /// allocating the next free order to the rest — the deterministic
    /// equivalent of the pinned workbook rows the operator-file flow carried.
    List<HistoricalRegistrationDataValue> deriveRoster(UUID teamId, UUID seasonId,
            Map<String, UUID> resolvedInAppearanceOrder) {
        Map<UUID, Long> orders = stats.registrationOrders(teamId);
        long next = orders.values().stream().mapToLong(Long::longValue).max().orElse(0L);
        List<HistoricalRegistrationDataValue> roster = new ArrayList<>(resolvedInAppearanceOrder.size());
        for (var entry : resolvedInAppearanceOrder.entrySet()) {
            long order = orders.containsKey(entry.getValue()) ? orders.get(entry.getValue()) : ++next;
            roster.add(new HistoricalRegistrationDataValue(seasonId, entry.getValue(), order, entry.getKey()));
        }
        return roster;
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
