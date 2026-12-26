package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The playerprofile module's domain beans (ADR-0001: one domain config owns
 * them).
 */
@Configuration
class PlayerProfileDomainConfig {

    @Bean
    CareerStatsService careerStatsService(CareerStatsRepository career, TransactionRunner tx) {
        return new CareerStatsServiceImpl(career, tx);
    }

    @Bean
    PlayerPowerService playerPowerService(PlayerPowerRepository powers,
            @Value("${app.ranking.default-power-score}") int defaultPower) {
        return new PlayerPowerServiceImpl(powers, defaultPower);
    }

    @Bean
    CurrentPlayerProfile currentPlayerProfile(CurrentAccountApi accounts,
            AccountDirectoryApi directory, PlayerProfileRepository profiles, Clock clock) {
        return new CurrentPlayerProfileImpl(accounts, directory, profiles, clock);
    }

    @Bean
    PlayerProfileService playerProfileService(CurrentPlayerProfile currentPlayerProfile,
            PlayerProfileRepository profiles, Clock clock, CurrentAccountApi accounts) {
        return new PlayerProfileServiceImpl(currentPlayerProfile, profiles, clock, accounts);
    }

    @Bean
    PlayerProfilePhotoService playerProfilePhotoService(
            CurrentPlayerProfile currentPlayerProfile, PlayerProfileRepository profiles,
            Clock clock) {
        return new PlayerProfilePhotoServiceImpl(currentPlayerProfile, profiles, clock);
    }
}
