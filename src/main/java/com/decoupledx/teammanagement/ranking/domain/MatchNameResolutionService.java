package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/// Batch name resolution (FEAT-003): EXACT names against the CURRENT team
/// roster FIRST (so previously imported unclaimed members claim their
/// history), then the REPLACED rows' preserved side mappings (a confirmed
/// REPLACE re-resolves without re-creating historical profiles), then
/// historical profiles for the unknown remainder — created in the batch's
/// first-appearance order (no membership; stats attach). An ambiguous
/// REFERENCED name (two current members sharing one fullName the batch
/// uses) makes resolution impossible: the whole batch is rejected naming
/// the conflict. Unreferenced same-named members stay untouched — account
/// profiles may legitimately share the fallback display name.
@RequiredArgsConstructor
class MatchNameResolutionService {

    private final PlayerProfileApi players;

    ResolvedMatchPlayers resolve(List<TeamMemberInfo> members, MatchBatchDataValue batch,
            Map<String, UUID> knownNames) {
        Map<String, List<UUID>> holders = new LinkedHashMap<>();
        for (var member : members) {
            holders.computeIfAbsent(member.fullName(), _ -> new ArrayList<>()).add(member.profileId());
        }
        Set<String> names = new LinkedHashSet<>();
        for (var game : batch.games()) {
            names.addAll(game.sideA());
            names.addAll(game.sideB());
        }
        for (String name : names) {
            List<UUID> sameNamed = holders.get(name);
            if (sameNamed != null && sameNamed.size() > 1) {
                throw new BusinessException(ErrorCode.IMPORT_NAME_CONFLICT,
                        "Two current members share the name \"" + name + "\"");
            }
        }
        List<String> missing = names.stream()
                .filter(name -> holders.get(name) == null && knownNames.get(name) == null)
                .toList();
        List<UUID> created = players.createHistoricalProfiles(missing);
        Map<String, UUID> resolved = new LinkedHashMap<>();
        int next = 0;
        for (String name : names) {
            List<UUID> sameNamed = holders.get(name);
            UUID id;
            if (sameNamed != null) {
                id = sameNamed.getFirst();
            } else {
                // A preserved mapping (replaced rows' sides) wins over creating
                // a NEW historical profile — never re-create on a re-import.
                UUID known = knownNames.get(name);
                id = known != null ? known : created.get(next++);
            }
            resolved.put(name, id);
        }
        return new ResolvedMatchPlayers(resolved, created.size());
    }
}
