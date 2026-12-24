package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The playerprofile module's domain beans (ADR-0001: one domain config owns
 * them).
 */
@Configuration
class PlayerProfileDomainConfig {

    @Bean
    CurrentPlayerProfile currentPlayerProfile(CurrentAccountApi accounts,
            AccountDirectoryApi directory, PlayerProfileRepository profiles, Clock clock) {
        return new CurrentPlayerProfileImpl(accounts, directory, profiles, clock);
    }

    @Bean
    PlayerProfileService playerProfileService(CurrentPlayerProfile currentPlayerProfile,
            PlayerProfileRepository profiles, Clock clock) {
        return new PlayerProfileServiceImpl(currentPlayerProfile, profiles, clock);
    }

    @Bean
    PlayerProfilePhotoService playerProfilePhotoService(
            CurrentPlayerProfile currentPlayerProfile, PlayerProfileRepository profiles,
            Clock clock) {
        return new PlayerProfilePhotoServiceImpl(currentPlayerProfile, profiles, clock);
    }
}
