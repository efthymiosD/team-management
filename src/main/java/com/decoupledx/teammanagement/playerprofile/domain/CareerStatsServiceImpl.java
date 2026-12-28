package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class CareerStatsServiceImpl implements CareerStatsService {

    private final CareerStatsRepository career;
    private final TransactionRunner tx;

    @Override
    public List<CareerStatsDataValue> careerStats(UUID teamId, Collection<UUID> profileIds) {
        return profileIds.isEmpty() ? List.of() : career.findAll(teamId, profileIds);
    }

    @Override
    public void replaceTeamCareer(UUID teamId, List<CareerStatsDataValue> rows) {
        Objects.requireNonNull(teamId);
        Set<UUID> profiles = new HashSet<>();
        for (CareerStatsDataValue row : rows) {
            if (row.profileId() == null || !profiles.add(row.profileId())
                    || row.fullName() == null || row.fullName().isBlank()
                    || row.games() < 0 || row.wins() < 0 || row.draws() < 0 || row.losses() < 0
                    || (long) row.wins() + row.draws() + row.losses() != row.games()
                    || row.points() < 0 || (row.games() == 0 && row.points() != 0)) {
                throw new IllegalArgumentException("Invalid per-player career totals");
            }
        }
        tx.run(() -> career.replace(teamId, rows));
    }
}
