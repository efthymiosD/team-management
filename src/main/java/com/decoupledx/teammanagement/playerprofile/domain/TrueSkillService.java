package com.decoupledx.teammanagement.playerprofile.domain;

import static com.decoupledx.teammanagement.playerprofile.domain.TruncatedNormal.SQRT_TWO;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingForecastDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSideDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingUpdateDataValue;
import java.util.Arrays;
import java.util.List;
import org.apache.commons.numbers.gamma.ErfDifference;
import org.apache.commons.numbers.gamma.InverseErf;

final class TrueSkillService implements RatingCalculation {

    private static final String CLASSIC_MODEL = "trueskill-classic-v1";
    private static final String GOAL_MARGIN_MODEL = "trueskill-goal-margin-v1";
    private static final String CONSTANT_MODEL = "trueskill-constant-085-v1";
    private static final double DECISIVE_WEIGHT = 0.85;

    private final RatingParametersConfig parameters;
    private final RatingEstimateDataValue initial;
    private final double driftVariance;
    private final double drawQuantile;
    private final String classicVersion;
    private final String goalMarginVersion;

    TrueSkillService(RatingParametersConfig parameters) {
        this.parameters = parameters;
        initial = new RatingEstimateDataValue(parameters.initialMean(), square(parameters.initialSigma()));
        driftVariance = square(parameters.tau());
        drawQuantile = SQRT_TWO * InverseErf.value(parameters.drawProbability());
        classicVersion = parameters.classicVersion();
        goalMarginVersion = parameters.goalMarginVersion();
    }

    @Override
    public RatingEstimateDataValue initialEstimate() {
        return initial;
    }

    @Override
    public String replayModelVersion() {
        return GOAL_MARGIN_MODEL + "@" + goalMarginVersion + ";" + CLASSIC_MODEL + "@" + classicVersion;
    }

    @Override
    public RatingForecastDataValue forecast(RatingSideDataValue sideA, RatingSideDataValue sideB) {
        MatchRatingScale scale = scale(sideA, sideB);
        double low = (scale.difference() - scale.margin()) / SQRT_TWO;
        double high = (scale.difference() + scale.margin()) / SQRT_TWO;
        return new RatingForecastDataValue(TruncatedNormal.cdf(scale.difference() - scale.margin()),
                0.5 * ErfDifference.value(low, high),
                TruncatedNormal.cdf(-scale.difference() - scale.margin()));
    }

    @Override
    public RatingForecastDataValue forecastAtVersion(String version, List<RatingEstimateDataValue> sideA,
            List<RatingEstimateDataValue> sideB) {
        return forVersion(version).forecast(new RatingSideDataValue(sideA, 0), new RatingSideDataValue(sideB, 0));
    }

    private TrueSkillService forVersion(String version) {
        if (replayModelVersion().equals(version)) {
            return this;
        }
        String prefix = GOAL_MARGIN_MODEL + "@";
        String[] tracks = version.split(";");
        if (tracks.length != 2 || !tracks[0].startsWith(prefix)) {
            throw new IllegalArgumentException("Unsupported forecast model version");
        }
        String[] values = tracks[0].substring(prefix.length()).split(":");
        if (values.length != 8) {
            throw new IllegalArgumentException("Invalid forecast model parameters");
        }
        double[] p = Arrays.stream(values).mapToDouble(Double::parseDouble).toArray();
        var historical = new TrueSkillService(new RatingParametersConfig(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7]));
        if (!historical.replayModelVersion().equals(version)) {
            throw new IllegalArgumentException("Invalid forecast model version");
        }
        return historical;
    }

    @Override
    public RatingUpdateDataValue classic(RatingSideDataValue sideA, RatingSideDataValue sideB, int scoreA, int scoreB) {
        validateScore(scoreA, scoreB);
        return update(sideA, sideB, Integer.compare(scoreA, scoreB), 1, CLASSIC_MODEL, classicVersion);
    }

    @Override
    public RatingUpdateDataValue scoreMarginWeighted(RatingSideDataValue sideA, RatingSideDataValue sideB,
                                                     int scoreA, int scoreB) {
        validateScore(scoreA, scoreB);
        long difference = Math.abs((long) scoreA - scoreB);
        long total = Math.max(1, (long) scoreA + scoreB);
        double strength = Math.min(1, Math.min(difference / parameters.goalCap(),
                ((double) difference / total) / parameters.shareCap()));
        double weight = difference == 0 ? 1 : Math.fma(1 - parameters.minWeight(), strength, parameters.minWeight());
        return update(sideA, sideB, Integer.compare(scoreA, scoreB), weight, GOAL_MARGIN_MODEL, goalMarginVersion);
    }

    private RatingUpdateDataValue update(RatingSideDataValue sideA, RatingSideDataValue sideB, int outcome,
            double weight, String model, String version) {
        MatchRatingScale scale = scale(sideA, sideB);
        NormalMoments moments = outcome == 0 ? TruncatedNormal.draw(scale.difference(), scale.margin())
                : TruncatedNormal.above(scale.margin() - outcome * scale.difference());
        double direction = outcome < 0 ? -1 : 1;
        return new RatingUpdateDataValue(model, version, weight,
                posteriors(sideA, scale, moments, direction, weight),
                posteriors(sideB, scale, moments, -direction, weight));
    }

    @Override
    public RatingUpdateDataValue constantDamped(RatingSideDataValue sideA, RatingSideDataValue sideB, int scoreA, int scoreB) {
        validateScore(scoreA, scoreB);
        int outcome = Integer.compare(scoreA, scoreB);
        return update(sideA, sideB, outcome, outcome == 0 ? 1 : DECISIVE_WEIGHT, CONSTANT_MODEL, classicVersion);
    }

    private List<RatingEstimateDataValue> posteriors(RatingSideDataValue side, MatchRatingScale scale,
            NormalMoments moments, double direction, double weight) {
        return side.named().stream().map(prior -> posterior(prior, scale, moments, direction, weight)).toList();
    }

    private RatingEstimateDataValue posterior(RatingEstimateDataValue prior, MatchRatingScale scale,
            NormalMoments moments, double direction, double weight) {
        double variance = prior.variance() + driftVariance;
        double gain = variance / scale.deviation();
        double share = gain / scale.deviation();
        double remainder = share > 0.5 ? square(scale.otherDeviation() * Math.sqrt(share)) : variance * (1 - share);
        double classicVariance = Math.fma(variance * share, moments.variance(), remainder);
        double ratio = classicVariance / variance;
        // Natural-parameter interpolation divided through by the classic variance:
        // q = v*/v, so vnew = v*/(λ + (1−λ)q) and the mean shift is λ/(λ + (1−λ)q).
        double normalizer = Math.fma(1 - weight, ratio, weight);
        double correction = direction * (weight / normalizer) * moments.mean();
        return new RatingEstimateDataValue(Math.fma(correction, gain, prior.mean()), classicVariance / normalizer);
    }

    private MatchRatingScale scale(RatingSideDataValue sideA, RatingSideDataValue sideB) {
        long count = sideA.size() + sideB.size();
        long guests = sideA.anonymousSlots() + sideB.anonymousSlots();
        double noise = parameters.beta() * Math.sqrt(count);
        double others = Math.hypot(noise, Math.sqrt(initial.variance() + driftVariance) * Math.sqrt(guests));
        double largest = 0;
        for (RatingSideDataValue side : List.of(sideA, sideB)) {
            for (RatingEstimateDataValue estimate : side.named()) {
                double sigma = Math.sqrt(estimate.variance() + driftVariance);
                others = Math.hypot(others, Math.min(largest, sigma));
                largest = Math.max(largest, sigma);
            }
        }
        double deviation = Math.hypot(others, largest);
        double difference = normalizedMean(sideA, deviation) - normalizedMean(sideB, deviation);
        double margin = drawQuantile * (noise / deviation);
        if (!Double.isFinite(deviation) || !Double.isFinite(difference) || !Double.isFinite(margin)) {
            throw new IllegalArgumentException("Match inputs exceed the finite rating range");
        }
        return new MatchRatingScale(deviation, difference, margin, others);
    }

    private double normalizedMean(RatingSideDataValue side, double deviation) {
        double named = side.named().stream().mapToDouble(estimate -> estimate.mean() / deviation).sum();
        return side.anonymousSlots() == 0 ? named
                : Math.fma(side.anonymousSlots(), initial.mean() / deviation, named);
    }

    private static double square(double value) {
        return value * value;
    }

    private static void validateScore(int scoreA, int scoreB) {
        if (scoreA < 0 || scoreB < 0) {
            throw new IllegalArgumentException("Scores must be nonnegative");
        }
    }
}
