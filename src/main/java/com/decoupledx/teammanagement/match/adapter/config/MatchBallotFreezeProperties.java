package com.decoupledx.teammanagement.match.adapter.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.match.ballot-freeze")
public record MatchBallotFreezeProperties(@DefaultValue("1h") Duration lead) {

    public MatchBallotFreezeProperties {
        if (lead.toMillis() < 1) {
            throw new IllegalArgumentException("Ballot freeze lead must be at least one millisecond");
        }
    }
}
