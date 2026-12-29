package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFreezeApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalService;
import com.decoupledx.teammanagement.matchsides.domain.port.ShadowComparisonService;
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
    ReferenceBalancer referenceBalancer() {
        return new ReferenceBalancer();
    }

    @Bean
    ProposalSnapshotsService proposalSnapshots(RankingRatingsApi ratings, PlayerProfileApi profiles,
            MatchApi matches, ReferenceBalancer balancer, Clock clock) {
        return new ProposalSnapshotsService(ratings, profiles, matches, balancer, clock);
    }

    @Bean
    InitialProposalService initialProposalService(MatchBallotFreezeApi matches, MatchRatingFactsApi facts, ProposalRepository proposals,
            ProposalSnapshotsService snapshots, TransactionRunner tx, Clock clock,
            @Value("${app.features.proposals-enabled}") boolean proposalsEnabled) {
        return new InitialProposalService(matches, facts, proposals, snapshots, tx, clock, proposalsEnabled);
    }

    @Bean
    ShadowComparisonService shadowComparisonService(TeamApi teams, CurrentAccountApi accounts, ProposalRepository proposals,
            MatchApi matches, PlayerProfileApi profiles) {
        return new ShadowComparisonServiceImpl(new ProposalViewsService(teams, accounts, false), proposals, matches, profiles);
    }

    @Bean
    ProposalService proposalService(MatchBallotFreezeApi matches, TeamApi teams, CurrentAccountApi accounts,
            ProposalRepository proposals, TransactionRunner tx, ReferenceBalancer balancer, ProposalSnapshotsService snapshots,
            InitialProposalService initial, Clock clock, @Value("${app.features.power-score-visible}") boolean powerVisible,
            @Value("${app.features.proposals-enabled}") boolean proposalsEnabled) {
        var views = new ProposalViewsService(teams, accounts, powerVisible);
        return new ProposalServiceImpl(matches, proposals, views, snapshots, balancer, initial, tx, clock, proposalsEnabled);
    }
}
