package com.decoupledx.teammanagement.matchsides

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.scheduling.annotation.AsyncConfigurer

@TestConfiguration(proxyBeanMethods = false)
class ProposalClockTestConfig implements AsyncConfigurer {

    private final ProposalEventExecutor events = new ProposalEventExecutor()

    @Bean
    ProposalEventExecutor proposalEventExecutor() {
        events
    }

    @Override
    ProposalEventExecutor getAsyncExecutor() {
        events
    }

    @Bean
    @Primary
    ProposalTestClock proposalTestClock() {
        new ProposalTestClock().tap { at(ProposalFixtures.FREEZE) }
    }
}
