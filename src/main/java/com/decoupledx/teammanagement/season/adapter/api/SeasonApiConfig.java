package com.decoupledx.teammanagement.season.adapter.api;

import com.decoupledx.teammanagement.season.domain.port.SeasonLifecycleService;
import com.decoupledx.teammanagement.season.domain.port.SeasonRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class SeasonApiConfig {

    @Bean
    SeasonApi seasonApi(SeasonRepository seasons, SeasonLifecycleService lifecycle) {
        return new SeasonApiImpl(seasons, lifecycle);
    }
}
