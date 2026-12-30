package com.decoupledx.teammanagement.match.adapter.scheduling;

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@RequiredArgsConstructor
class MatchBallotCloseScheduler {

    private final MatchBallotCloseJobs jobs;

    @Scheduled(fixedDelay = 1000,
            initialDelayString = "${app.match.ballot.worker-initial-delay:PT1S}")
    void runDue() {
        jobs.runDue();
    }
}
