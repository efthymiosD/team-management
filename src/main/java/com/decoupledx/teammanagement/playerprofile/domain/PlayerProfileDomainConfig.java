package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.DisplayPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayService;
import com.decoupledx.teammanagement.playerprofile.domain.port.HistoricalProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerClaimService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileReadService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingService;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingIdentityRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayService;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RatingParametersConfig.class)
class PlayerProfileDomainConfig {

    @Bean
    CareerStatsService careerStatsService(CareerStatsRepository career, TransactionRunner tx) {
        return new CareerStatsServiceImpl(career, tx);
    }

    @Bean
    RatingCalculation ratingCalculation(RatingParametersConfig parameters) {
        return new TrueSkillService(parameters);
    }

    @Bean
    RatingReplayService ratingReplayService(RatingReplayRepository replay, RatingIdentityRepository identities,
            RatingCalculation calculation) {
        return new RatingReplayServiceImpl(replay, identities, calculation);
    }

    @Bean
    ForecastReplayService forecastReplayService(RatingCalculation calculation) {
        return new ForecastReplayServiceImpl(calculation);
    }

    @Bean
    PlayerRatingService playerRatingService(PlayerRatingRepository ratings, RatingIdentityRepository identities,
            RatingCalculation calculation) {
        return new PlayerRatingServiceImpl(ratings, identities, calculation.initialEstimate());
    }

    @Bean
    DisplayPowerService displayPowerService(PlayerRatingService ratings, RatingCalculation calculation,
            @Value("${app.ranking.default-power-score}") int defaultPower) {
        return new DisplayPowerServiceImpl(ratings, calculation.initialEstimate().mean(), defaultPower);
    }

    @Bean
    ProfileContactsService profileContactsService(AccountDirectoryApi directory) {
        return new ProfileContactsService(directory);
    }

    @Bean
    CurrentPlayerProfile currentPlayerProfile(CurrentAccountApi accounts,
            AccountDirectoryApi directory, PlayerProfileRepository profiles, Clock clock) {
        return new CurrentPlayerProfileImpl(accounts, directory, profiles, clock);
    }

    @Bean
    PlayerProfileReadService playerProfileReadService(CurrentPlayerProfile currentPlayerProfile,
            PlayerProfileRepository profiles, ProfileContactsService contacts) {
        return new PlayerProfileReadServiceImpl(currentPlayerProfile, profiles, contacts);
    }

    @Bean
    PlayerClaimService playerClaimService(PlayerProfileRepository profiles, Clock clock,
            CurrentAccountApi accounts, ProfileContactsService contacts, RatingIdentityRepository identities,
            DomainEventPublisher events) {
        return new PlayerClaimServiceImpl(profiles, clock, accounts, contacts, identities, events);
    }

    @Bean
    HistoricalProfileService historicalProfileService(PlayerProfileRepository profiles, Clock clock) {
        return new HistoricalProfileServiceImpl(profiles, clock);
    }

    @Bean
    PlayerProfileService playerProfileService(CurrentPlayerProfile currentPlayerProfile,
            PlayerProfileRepository profiles, Clock clock, ProfileContactsService contacts) {
        return new PlayerProfileServiceImpl(currentPlayerProfile, profiles, clock, contacts);
    }

    @Bean
    PlayerProfilePhotoService playerProfilePhotoService(
            CurrentPlayerProfile currentPlayerProfile, PlayerProfileRepository profiles,
            Clock clock, ProfileContactsService contacts) {
        return new PlayerProfilePhotoServiceImpl(currentPlayerProfile, profiles, clock, contacts);
    }
}
