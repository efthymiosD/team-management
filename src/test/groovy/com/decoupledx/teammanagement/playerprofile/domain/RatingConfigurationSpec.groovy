package com.decoupledx.teammanagement.playerprofile.domain

import com.decoupledx.common.event.DomainEventPublisher
import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi
import com.decoupledx.teammanagement.playerprofile.domain.port.CareerStatsRepository
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingRepository
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingIdentityRepository
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayRepository
import java.time.Clock
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import spock.lang.Specification

class RatingConfigurationSpec extends Specification {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PlayerProfileDomainConfig)
            .withPropertyValues("app.ranking.default-power-score=50")
            .withBean(CareerStatsRepository, { Stub(CareerStatsRepository) })
            .withBean(TransactionRunner, { Stub(TransactionRunner) })
            .withBean(PlayerRatingRepository, { Stub(PlayerRatingRepository) })
            .withBean(PlayerProfileRepository, { Stub(PlayerProfileRepository) })
            .withBean(RatingIdentityRepository, { Stub(RatingIdentityRepository) })
            .withBean(RatingReplayRepository, { Stub(RatingReplayRepository) })
            .withBean(DomainEventPublisher, { Stub(DomainEventPublisher) })
            .withBean(AccountDirectoryApi, { Stub(AccountDirectoryApi) })
            .withBean(CurrentAccountApi, { Stub(CurrentAccountApi) })
            .withBean(Clock, { Clock.systemUTC() })

    def "BV-078: startup rejects invalid rating model properties"() {
        expect:
        contextRunner.withPropertyValues("app.player-power.${parameter}=${value}").run { context ->
            assert context.startupFailure != null
            Throwable root = context.startupFailure
            while (root.cause != null) {
                root = root.cause
            }
            assert root.message.startsWith("app.player-power: ${parameter} ")
        }

        where:
        parameter          | value
        "initial-mean"     | "NaN"
        "initial-sigma"    | "-1"
        "initial-sigma"    | "0"
        "initial-sigma"    | "1e200"
        "beta"             | "Infinity"
        "beta"             | "0"
        "tau"              | "-0.1"
        "tau"              | "NaN"
        "draw-probability" | "0"
        "draw-probability" | "1"
        "min-weight"       | "0"
        "min-weight"       | "1.01"
        "goal-cap"         | "0"
        "goal-cap"         | "Infinity"
        "share-cap"        | "-0.4"
        "share-cap"        | "1.01"
    }

    def "valid overrides reach the application's calculation with unchanged display configuration"() {
        expect:
        contextRunner.withPropertyValues("app.player-power.initial-mean=21", "app.player-power.initial-sigma=5",
                "app.player-power.tau=0").run { context ->
            assert context.startupFailure == null
            def initial = context.getBean(RatingCalculation).initialEstimate()
            assert initial.mean() == 21d
            assert initial.variance() == 25d
        }
    }
}
