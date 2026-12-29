package com.decoupledx.teammanagement.playerprofile.domain

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue
import spock.lang.Specification

import java.time.Instant

class ForecastReplaySpec extends Specification {

    private static final UUID A = new UUID(0, 1)
    private static final UUID B = new UUID(0, 2)
    private static final Instant FIRST = Instant.parse("2026-07-07T18:00:00Z")
    private final forecasts = new ForecastReplayServiceImpl(new TrueSkillService(
            new RatingParametersConfig(25d, 25d / 3, 25d / 6, 25d / 300, 0.1d, 0.75d, 5d, 0.4d)))

    def "same-time facts are ordered by source and the second outcome cannot affect either forecast"() {
        given:
        def first = game("source:09", 1, 0)
        def secondWin = game("source:10", 2, 0)
        def secondLoss = game("source:10", 0, 2)
        def unresolved = new RatingReplayGameDataValue("source:11", null, false, 8, 0, [A], [B], 0, 0)

        when:
        def win = forecasts.compare([secondWin, unresolved, first])
        def loss = forecasts.compare([first, secondLoss])
        def (neutral, classic, constant, margin) = win.ordinary().models()

        then:
        win == forecasts.compare([first, secondWin, unresolved])
        win.missingOrIneligible() == 1
        win.ordinary() == win.completeNamed()
        neutral.expectedScoreMse() == 0.25d && neutral.brier() == null
        classic.expectedScoreMse() < constant.expectedScoreMse()
        constant.expectedScoreMse() < margin.expectedScoreMse()
        margin.expectedScoreMse() < neutral.expectedScoreMse()
        win.ordinary().models().drop(1).withIndex().each { model, i ->
            def other = loss.ordinary().models()[i + 1]
            assert model.calibration()*.meanForecast() == other.calibration()*.meanForecast()
            assert model.calibration()*.observedFrequencies() != other.calibration()*.observedFrequencies()
            assert model.expectedScoreMse() < other.expectedScoreMse()
            assert model.brier() < other.brier()
        }
    }

    def "the complete-named replay cannot inherit a guest game's posterior"() {
        given:
        def earlier = new RatingReplayGameDataValue("source:01", FIRST.minusSeconds(1), true,
                7, 0, [A], [], 0, 1)
        def later = game("source:02", 1, 0)

        when:
        def report = forecasts.compare([earlier, later])

        then:
        report.completeNamed() == forecasts.compare([later]).ordinary()
        report.completeNamed().models()*.expectedScoreMse().every { Math.abs(it - 0.25d) < 1e-12d }
        report.ordinary().guestSlots() == 1
        report.ordinary().models().drop(1).every { it.expectedScoreMse() < 0.25d }
    }

    private static RatingReplayGameDataValue game(String source, int a, int b) {
        new RatingReplayGameDataValue(source, FIRST, true, a, b, [A], [B], 0, 0)
    }
}
