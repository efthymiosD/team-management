package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi;
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class PlayerProfileApiConfig {

    @Bean
    PlayerProfileApi playerprofileApi(CurrentPlayerProfile currentPlayer,
                                      PlayerProfileService profileService, PlayerProfilePhotoService photoService,
                                      PlayerProfileRepository profiles, AccountDirectoryApi directory,
                                      CareerStatsService career, PlayerPowerService powers) {
        return new PlayerProfileApiImpl(currentPlayer, profileService, photoService, profiles,
                directory, career, powers);
    }
}
