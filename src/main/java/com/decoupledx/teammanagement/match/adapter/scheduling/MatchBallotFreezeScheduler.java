package com.decoupledx.teammanagement.match.adapter.scheduling;

import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeJobs;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@RequiredArgsConstructor
class MatchBallotFreezeScheduler {

    private final MatchBallotFreezeJobs freezes;

    @Scheduled(fixedDelay = 1000, initialDelayString = "${app.match.ballot-freeze.worker-initial-delay:PT1S}")
    void freezeDueBallots() {
        freezes.freezeDueBallots();
    }
}
