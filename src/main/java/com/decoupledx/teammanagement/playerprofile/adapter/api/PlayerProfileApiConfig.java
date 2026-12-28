package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsService;
import com.decoupledx.teammanagement.playerprofile.domain.port.DisplayPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.HistoricalProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerClaimService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileReadService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingService;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class PlayerProfileApiConfig {

    @Bean
    RatingReplayApi ratingReplayApi(RatingReplayService replay) {
        return new RatingReplayApiImpl(replay);
    }

    @Bean
    PlayerProfileApi playerprofileApi(PlayerProfileReadService profiles, PlayerProfileService profileService,
            PlayerProfilePhotoService photoService, PlayerClaimService claims, CareerStatsService career,
            PlayerRatingService ratings, DisplayPowerService displayPower, HistoricalProfileService historical,
            RatingCalculation calculation) {
        return new PlayerProfileApiImpl(profiles, profileService, photoService, claims, career, ratings, displayPower,
                historical, calculation);
    }
}
