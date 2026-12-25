package com.decoupledx.teammanagement.season.domain;

import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.season.domain.port.SeasonLifecycleService;
import com.decoupledx.teammanagement.season.domain.port.SeasonRepository;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The season module's domain beans (ADR-0001: one domain config owns them).
 */
@Configuration
class SeasonDomainConfig {

    @Bean
    SeasonPermissionsService seasonPermissions(TeamApi teams) {
        return new SeasonPermissionsService(teams);
    }

    @Bean
    SeasonLifecycleService seasonLifecycleService(SeasonPermissionsService permissions,
            SeasonRepository seasons, DomainEventPublisher events, TransactionRunner tx,
            Clock clock) {
        return new SeasonLifecycleServiceImpl(permissions, seasons, events, tx, clock);
    }
}
