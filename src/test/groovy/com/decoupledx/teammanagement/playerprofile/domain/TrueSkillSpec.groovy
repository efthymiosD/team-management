package com.decoupledx.teammanagement.playerprofile.domain

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSideDataValue
import spock.lang.Specification

class TrueSkillSpec extends Specification {

    private static final double SIGMA = 25d / 3
    private static final double TOLERANCE = 2e-10
    private static final RatingSideDataValue UNEQUAL_A = side(estimate(31, 20), estimate(24, 80))
    private static final RatingSideDataValue UNEQUAL_B = side(estimate(17, 40), estimate(27, 50))

    private final RatingCalculation rating = model()
    private final RatingSideDataValue five = side(*Collections.nCopies(5, rating.initialEstimate()))

    def "BV-058: classic win depends on outcome only and an equal-prior draw changes uncertainty, not means"() {
        when:
        def narrow = rating.classic(five, five, 10, 9)
        def clear = rating.classic(five, five, 10, 1)
        def draw = rating.classic(five, five, 0, 0)
        def forecast = rating.forecast(five, five)

        then:
        narrow == clear
        assertTeam(clear.sideA(), 26.965875696635408d, 65.84712416121485d)
        assertTeam(clear.sideB(), 23.034124303364585d, 65.84712416121485d)
        assertTeam(draw.sideA(), 25d, 63.90101287098227d)
        draw.sideA() == draw.sideB()
        draw.sideA().every { it.sigma() < SIGMA }
        near(forecast.aWins(), 0.47759314651748275d)
        near(forecast.draw(), 0.04481370696500877d)
        forecast.aWins() == forecast.bWins()
        near(forecast.expectedScoreA(), 0.5d)
        rating.forecast(five, five) == forecast
        five.named().every { it == estimate(25, SIGMA ** 2) }
    }

    def "BV-072: the independent 5v5 scoreline vectors match the approved weights and cap"() {
        when:
        def classic = rating.classic(five, five, 10, 1)
        def result = rating.scoreMarginWeighted(five, five, scoreA, scoreB)

        then:
        near(result.weight(), weight)
        assertTeam(result.sideA(), winner, variance)
        assertTeam(result.sideB(), 50d - winner, variance)
        result.sideA().every { it.mean() <= classic.sideA().first().mean() }
        result.sideB().every { it.mean() >= classic.sideB().first().mean() }
        result.sideA().every { it.sigma() >= classic.sideA().first().sigma() }

        where:
        scoreA | scoreB | weight              | winner               | variance
        1      | 0      | 0.8d                | 26.589195202863174d  | 66.53773558676416d
        3      | 1      | 0.85d               | 26.68410413859248d   | 66.36372818132357d
        12     | 10     | 0.8068181818181818d | 26.60216662713533d   | 66.51395359126371d
        10     | 9      | 0.7828947368421053d | 26.556611994852577d  | 66.59747410815088d
        10     | 1      | 1d                  | 26.965875696635408d  | 65.84712416121485d
        20     | 0      | 1d                  | 26.965875696635408d  | 65.84712416121485d
    }

    def "BV-073: draws with unequal priors match independent vectors and reverse by slot"() {
        when:
        def draw = rating.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 0, 0)
        def otherDraw = rating.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 8, 8)
        def reversed = rating.scoreMarginWeighted(UNEQUAL_B, UNEQUAL_A, 8, 8)
        def win = rating.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 12, 10)
        def reversedWin = rating.scoreMarginWeighted(UNEQUAL_B, UNEQUAL_A, 10, 12)
        def forecast = rating.forecast(UNEQUAL_A, UNEQUAL_B)
        def reverseForecast = rating.forecast(UNEQUAL_B, UNEQUAL_A)

        then:
        draw == otherDraw
        draw.sideA() == rating.classic(UNEQUAL_A, UNEQUAL_B, 8, 8).sideA()
        draw.sideB() == rating.classic(UNEQUAL_A, UNEQUAL_B, 8, 8).sideB()
        assertEstimates(draw.sideA(), [[30.153024653743362d, 18.466453992845643d],
                                      [20.61298057472311d, 55.371928513024244d]])
        assertEstimates(draw.sideB(), [[18.693656705930053d, 33.84712127987484d],
                                      [29.116997385766762d, 40.382889005775816d]])
        assertReversed(draw, reversed)
        assertReversed(win, reversedWin)
        near(forecast.aWins(), 0.7316712158138413d)
        near(forecast.draw(), 0.04106665183956948d)
        near(forecast.bWins(), 0.22726213234657378d)
        near(forecast.aWins() + forecast.draw() + forecast.bWins(), 1d)
        near(reverseForecast.aWins(), forecast.bWins())
        near(reverseForecast.draw(), forecast.draw())
        near(reverseForecast.expectedScoreA(), 1d - forecast.expectedScoreA())
    }

    def "BV-074: interpolation uses drifted natural parameters exactly once"() {
        given:
        def fastDrift = model(2d)

        when:
        def intermediate = fastDrift.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 3, 1)
        def full = fastDrift.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 10, 1)
        def classic = fastDrift.classic(UNEQUAL_A, UNEQUAL_B, 3, 1)
        def forecast = fastDrift.forecast(UNEQUAL_A, UNEQUAL_B)

        then:
        near(intermediate.weight(), 0.85d)
        assertEstimates(intermediate.sideA(), [[31.568166613496434d, 23.12991506612265d],
                                              [26.020905937849747d, 73.16821371340416d]])
        assertEstimates(intermediate.sideB(), [[15.952778046554846d, 41.05987285911874d],
                                              [25.711319406684282d, 49.55968536354318d]])
        near(forecast.aWins(), 0.7256446896165342d)
        near(forecast.draw(), 0.04040092634201682d)
        near(forecast.bWins(), 0.2339543840414343d)
        full.sideA() == classic.sideA()
        full.sideB() == classic.sideB()
        full.weight() == 1d
        full.modelIdentifier() != classic.modelIdentifier()
        full.parameterVersion() != classic.parameterVersion()
        full.modelIdentifier() == rating.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 3, 1).modelIdentifier()
        full.parameterVersion() != rating.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 3, 1).parameterVersion()

        and: "Changing only the margin rule leaves the classic identity and calculation alone"
        def differentMarginRule = model(2d, 0.6d)
        differentMarginRule.classic(UNEQUAL_A, UNEQUAL_B, 3, 1) == classic
        differentMarginRule.scoreMarginWeighted(UNEQUAL_A, UNEQUAL_B, 3, 1).parameterVersion() != full.parameterVersion()
    }

    def "anonymous slots contribute independent priors and have no reusable posterior"() {
        given:
        def withGuests = new RatingSideDataValue([estimate(30, 30)], 2)
        def explicit = side(estimate(30, 30), rating.initialEstimate(), rating.initialEstimate())

        when:
        def guestUpdate = rating.scoreMarginWeighted(withGuests, UNEQUAL_B, 1, 0)
        def explicitUpdate = rating.scoreMarginWeighted(explicit, UNEQUAL_B, 1, 0)
        def guestForecast = rating.forecast(withGuests, UNEQUAL_B)
        def explicitForecast = rating.forecast(explicit, UNEQUAL_B)

        then:
        near(guestForecast.aWins(), explicitForecast.aWins())
        near(guestForecast.draw(), explicitForecast.draw())
        near(guestForecast.bWins(), explicitForecast.bWins())
        assertEstimates(guestUpdate.sideA(), [[explicitUpdate.sideA()[0].mean(), explicitUpdate.sideA()[0].variance()]])
        assertEstimates(guestUpdate.sideB(), explicitUpdate.sideB().collect { [it.mean(), it.variance()] })
        rating.scoreMarginWeighted(withGuests, UNEQUAL_B, 1, 0) == guestUpdate
        rating.initialEstimate() == estimate(25, SIGMA ** 2)
    }

    def "BV-078: valid extreme scores retain bounded weights even when goals sum above int range"() {
        given:
        int max = Integer.MAX_VALUE

        when:
        def nearTie = rating.scoreMarginWeighted(five, five, max, max - 1)
        def cap = rating.scoreMarginWeighted(five, five, max, 0)
        def tie = rating.scoreMarginWeighted(five, five, max, max)

        then:
        Math.abs(nearTie.weight() - (0.75d + 0.25d / ((2L * max - 1) * 0.4d))) <= Math.ulp(0.75d)
        nearTie.weight() > 0.75d
        nearTie.weight() < cap.weight()
        cap == rating.scoreMarginWeighted(five, five, 20, 0)
        tie == rating.scoreMarginWeighted(five, five, 0, 0)
        nearTie.sideA().first().mean() < cap.sideA().first().mean()
        [nearTie, cap, tie].every { finite(it) }
    }

    def "BV-078: surprise draw and upset remain accurate beyond ordinary double CDF range"() {
        given:
        def strong = side(estimate(1000, 81))
        def weak = side(estimate(0, 1))

        when:
        def forecast = rating.forecast(strong, weak)
        def draw = rating.classic(strong, weak, 8, 8)
        def upset = rating.classic(strong, weak, 0, Integer.MAX_VALUE)

        then:
        [forecast.aWins(), forecast.draw(), forecast.bWins()] == [1d, 0d, 0d]
        assertEstimates(draw.sideA(), [[306.50060551758156d, 24.800182616770805d]])
        assertEstimates(draw.sideB(), [[8.62043825117451d, 0.9982597391901074d]])
        assertEstimates(upset.sideA(), [[305.47305503413384d, 24.80016646935912d]])
        assertEstimates(upset.sideB(), [[8.633211060441543d, 0.9982597366951137d]])
        assertReversed(draw, rating.classic(weak, strong, 8, 8))
    }

    def "BV-078: a long streak produces valid posteriors and forecasts without reusing drift"() {
        given:
        def a = five
        def b = five
        def initialForecast = rating.forecast(a, b)

        expect:
        1500.times {
            def updated = rating.scoreMarginWeighted(a, b, Integer.MAX_VALUE, Integer.MAX_VALUE - 1)
            assert finite(updated)
            a = new RatingSideDataValue(updated.sideA(), 0)
            b = new RatingSideDataValue(updated.sideB(), 0)
        }
        rating.forecast(a, b).expectedScoreA() > initialForecast.expectedScoreA()
        near(rating.forecast(a, b).expectedScoreA() + rating.forecast(b, a).expectedScoreA(), 1d)
        finite(rating.scoreMarginWeighted(a, b, 0, 0))
    }

    private static RatingCalculation model(double tau = 25d / 300, double minWeight = 0.75d) {
        new TrueSkillService(new RatingParametersConfig(25d, SIGMA, 25d / 6, tau, 0.10d, minWeight, 5d, 0.40d))
    }

    private static RatingSideDataValue side(RatingEstimateDataValue... named) {
        new RatingSideDataValue(named.toList(), 0)
    }

    private static RatingEstimateDataValue estimate(double mean, double variance) {
        new RatingEstimateDataValue(mean, variance)
    }

    private static boolean near(double value, double expected) {
        assert Math.abs(value - expected) <= TOLERANCE
        true
    }

    private static boolean assertTeam(List estimates, double mean, double variance) {
        assert estimates.size() == 5
        assertEstimates(estimates, Collections.nCopies(5, [mean, variance]))
    }

    private static boolean assertEstimates(List actual, List<List<Double>> expected) {
        assert actual.size() == expected.size()
        actual.eachWithIndex { value, i ->
            near(value.mean(), expected[i][0])
            near(value.variance(), expected[i][1])
            assert value.variance() > 0
        }
        true
    }

    private static boolean assertReversed(result, reversed) {
        assert result.weight() == reversed.weight()
        assertEstimates(result.sideA(), reversed.sideB().collect { [it.mean(), it.variance()] })
        assertEstimates(result.sideB(), reversed.sideA().collect { [it.mean(), it.variance()] })
    }

    private static boolean finite(update) {
        (update.sideA() + update.sideB()).every { Double.isFinite(it.mean()) && Double.isFinite(it.variance()) && it.variance() > 0 }
    }
}
