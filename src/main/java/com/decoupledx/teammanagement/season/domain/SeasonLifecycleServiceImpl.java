package com.decoupledx.teammanagement.season.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.season.adapter.api.SeasonEndInfo;
import com.decoupledx.teammanagement.season.adapter.api.SeasonEnded;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import com.decoupledx.teammanagement.season.domain.port.SeasonDataValue;
import com.decoupledx.teammanagement.season.domain.port.SeasonLifecycleService;
import com.decoupledx.teammanagement.season.domain.port.SeasonRepository;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class SeasonLifecycleServiceImpl implements SeasonLifecycleService {

    private final SeasonPermissionsService permissions;
    private final SeasonRepository seasons;
    private final DomainEventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    @Override
    public SeasonEndInfo endSeason(UUID teamId) {
        UUID admin = permissions.requireSeasonAdmin(teamId);
        return tx.run(() -> {
            SeasonDataValue open = seasons.lockOpenExisting(teamId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.SEASON_ALREADY_ENDED));
            seasons.markEnded(open.id(), admin, clock.instant());
            // The next season auto-opens inside the same transaction (the
            // lazy-create guard now finds no open row and inserts sequence+1).
            SeasonDataValue next = seasons.lockOpenByTeam(teamId);
            events.publish(new SeasonEnded(open.id(), teamId, open.sequence(), admin,
                    clock.instant()));
            return new SeasonEndInfo(open.id(), open.sequence(), next.id(), next.sequence());
        });
    }

    @Override
    public List<SeasonInfo> seasons(UUID teamId) {
        permissions.requireSeasonMember(teamId);
        return tx.runReadOnly(() -> seasons.seasonsOfTeam(teamId).stream()
                .map(season -> new SeasonInfo(season.id(), season.teamId(), season.sequence()))
                .toList());
    }
}
