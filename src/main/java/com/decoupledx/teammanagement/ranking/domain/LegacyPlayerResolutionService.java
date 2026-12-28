package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class LegacyPlayerResolutionService {

    private final PlayerProfileApi players;

    ResolvedLegacyPlayers resolve(List<TeamMemberInfo> members, LegacyDatasetDataValue dataset) {
        Set<String> workbookRoster = Set.copyOf(dataset.roster().values());
        Map<String, UUID> known = new HashMap<>();
        for (var member : members) {
            if (workbookRoster.contains(member.fullName())
                    && known.putIfAbsent(member.fullName(), member.profileId()) != null) {
                throw new BusinessException(ErrorCode.LEGACY_IMPORT_CONFLICT);
            }
        }
        Set<String> names = new LinkedHashSet<>(workbookRoster);
        for (var game : dataset.games()) {
            names.addAll(game.sideA());
            names.addAll(game.sideB());
        }
        names.removeAll(known.keySet());
        var missing = List.copyOf(names);
        var created = players.createHistoricalProfiles(missing);
        for (int i = 0; i < missing.size(); i++) {
            known.put(missing.get(i), created.get(i));
        }
        return new ResolvedLegacyPlayers(known, created.size());
    }
}
