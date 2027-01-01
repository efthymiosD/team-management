package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PowerProfileInfo;

import java.util.*;
import java.util.stream.Collectors;

/// The history page's per-side CURRENT power inputs (FEAT-004, D2): the
/// cheap display path only. Alias resolution happens FIRST over the whole
/// page's participant ids (retired/merged ids map to their canonical
/// profile), then ONE batched `powerProfiles` read covers the canonical ids —
/// never a per-record lookup. A participant the profile API cannot resolve
/// (no profile, no alias) contributes the CONFIGURED default, derived from
/// the initial estimate — never a hardcoded constant.
class HistoryPowerResolver {

    private final PlayerProfileApi profiles;
    private final int defaultPower;

    HistoryPowerResolver(PlayerProfileApi profiles) {
        this.profiles = profiles;
        this.defaultPower = (int) Math.round(profiles.scoringPower(profiles.initialRating().mean()));
    }

    /// Power per participant id (the ids as recorded on the result sides).
    /// Every requested id gets an entry: known profiles carry their display
    /// power, unresolved ones the configured default.
    Map<UUID, Integer> resolve(Collection<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, UUID> aliases = profiles.ratingAliases(profileIds);
        List<UUID> canonical = profileIds.stream()
                .map(id -> aliases.getOrDefault(id, id))
                .distinct()
                .toList();
        Map<UUID, Integer> byCanonical = profiles.powerProfiles(canonical).stream()
                .collect(Collectors.toMap(PowerProfileInfo::profileId, PowerProfileInfo::power, (a, b) -> a,
                        HashMap::new));
        Map<UUID, Integer> byParticipant = new HashMap<>();
        for (UUID id : profileIds) {
            byParticipant.put(id, byCanonical.getOrDefault(aliases.getOrDefault(id, id), defaultPower));
        }
        return Map.copyOf(byParticipant);
    }

    /// The side total: guests are slots, never participants — a side without
    /// any named participant carries NO total; otherwise the participants'
    /// resolved powers sum (an unresolved id contributes the default).
    Integer sideTotal(List<ResultParticipantInfo> side, Map<UUID, Integer> powers) {
        List<UUID> participants = side.stream()
                .map(ResultParticipantInfo::profileId)
                .filter(Objects::nonNull)
                .toList();
        if (participants.isEmpty()) {
            return null;
        }
        return participants.stream().mapToInt(id -> powers.getOrDefault(id, defaultPower)).sum();
    }
}
