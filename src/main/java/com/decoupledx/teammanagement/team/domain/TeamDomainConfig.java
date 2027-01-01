package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.team.adapter.api.UnresolvedMatchGuard;
import com.decoupledx.teammanagement.team.adapter.config.MemberImportProperties;
import com.decoupledx.teammanagement.team.domain.port.CreateTeamService;
import com.decoupledx.teammanagement.team.domain.port.ImportLockPort;
import com.decoupledx.teammanagement.team.domain.port.MemberImportService;
import com.decoupledx.teammanagement.team.domain.port.ProfileClaimService;
import com.decoupledx.teammanagement.team.domain.port.TeamAdministrationService;
import com.decoupledx.teammanagement.team.domain.port.TeamInviteRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamInviteService;
import com.decoupledx.teammanagement.team.domain.port.TeamLogoService;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamProfileManagementService;
import com.decoupledx.teammanagement.team.domain.port.TeamQueryService;
import com.decoupledx.teammanagement.team.domain.port.TeamRegistrationService;
import com.decoupledx.teammanagement.team.domain.port.TeamRepository;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Domain-internal wiring; nothing here is visible to other modules (ADR-0001
 * rule 3: the only framework annotation inside the domain package). The
 * person's profile facts come from the playerprofile edge.
 */
@Configuration
@EnableConfigurationProperties(MemberImportProperties.class)
class TeamDomainConfig {

    @Bean
    CreateTeamService createTeamService(PlayerProfileApi players, TeamRepository teams,
                                        TeamMembershipRepository memberships, TeamQueryService teamQuery, Clock clock,
                                        TransactionRunner tx) {
        return new CreateTeamServiceImpl(players, teams, memberships, teamQuery, clock, tx);
    }

    @Bean
    TeamQueryService teamQueryService(TeamPermissionsService permissions, TeamRepository teams,
            TeamMembershipRepository memberships, PlayerProfileApi players,
            TeamViewsService views) {
        return new TeamQueryServiceImpl(permissions, teams, memberships, players, views);
    }

    @Bean
    TeamProfileManagementService teamProfileManagementService(TeamPermissionsService permissions,
            TeamRepository teams, TeamQueryService teamQuery, Clock clock, TransactionRunner tx) {
        return new TeamProfileManagementServiceImpl(permissions, teams, teamQuery, clock, tx);
    }

    @Bean
    TeamRegistrationService teamRegistrationService(TeamPermissionsService permissions,
                                                    PlayerProfileApi players, TeamMembershipRepository memberships, Clock clock,
                                                    TransactionRunner tx) {
        return new TeamRegistrationServiceImpl(permissions, players, memberships, clock, tx);
    }

    @Bean
    MemberImportService memberImportService(TeamPermissionsService permissions,
            TeamQueryService teamQuery, PlayerProfileApi players,
            TeamMembershipRepository memberships, ImportLockPort importLocks,
            MemberImportProperties limits, Clock clock, TransactionRunner tx) {
        return new MemberBatchImportServiceImpl(permissions, teamQuery, players, memberships,
                importLocks, limits.maxPlayers(), clock, tx);
    }

    @Bean
    TeamAdministrationService teamAdministrationService(TeamPermissionsService permissions,
                                                        PlayerProfileApi players, TeamMembershipRepository memberships,
                                                        UnresolvedMatchGuard unresolvedMatches, TeamViewsService views,
                                                        TransactionRunner tx) {
        return new TeamAdministrationServiceImpl(permissions, players, memberships,
                unresolvedMatches, views, tx);
    }

    @Bean
    TeamLogoService teamLogoService(TeamPermissionsService permissions, TeamRepository teams,
            TeamQueryService teamQuery, Clock clock, TransactionRunner tx) {
        return new TeamLogoServiceImpl(permissions, teams, teamQuery, clock, tx);
    }

    @Bean
    ProfileClaimService profileClaimService(PlayerProfileApi players,
            TeamMembershipRepository memberships, TeamRepository teams,
            TeamPermissionsService permissions, TransactionRunner tx) {
        return new ProfileClaimServiceImpl(players, memberships, teams, permissions, tx);
    }

    @Bean
    TeamViewsService teamViews() {
        return new TeamViewsService();
    }

    @Bean
    TeamPermissionsService teamPermissions(CurrentAccountApi accounts, PlayerProfileApi players,
            TeamMembershipRepository memberships) {
        return new TeamPermissionsService(accounts, players, memberships);
    }

    @Bean
    TeamInviteService teamInviteService(TeamPermissionsService permissions,
                                        PlayerProfileApi players, TeamRepository teams,
                                        TeamMembershipRepository memberships, TeamInviteRepository invites,
                                        TeamViewsService views, Clock clock, TransactionRunner tx) {
        return new TeamInviteServiceImpl(permissions, players, teams, memberships, invites,
                views, clock, tx);
    }
}
