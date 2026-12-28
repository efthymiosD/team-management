package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalService;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MatchSidesDomainConfig {

    @Bean
    ProposalService proposalService(MatchApi matches, TeamApi teams, CurrentAccountApi accounts,
            RankingRatingsApi ratings, PlayerProfileApi profiles, ProposalRepository proposals, TransactionRunner tx,
            Clock clock, @Value("${app.features.power-score-visible}") boolean powerVisible) {
        var balancer = new ReferenceBalancer();
        var views = new ProposalViewsService(teams, accounts, powerVisible);
        var snapshots = new ProposalSnapshotsService(ratings, profiles, proposals, balancer);
        return new ProposalServiceImpl(matches, proposals, views, snapshots, balancer, tx, clock);
    }
}
