package com.decoupledx.teammanagement.playerprofile.domain;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.player-power")
record RatingParametersConfig(
        @DefaultValue("25") double initialMean,
        @DefaultValue("8.333333333333334") double initialSigma,
        @DefaultValue("4.166666666666667") double beta,
        @DefaultValue("0.08333333333333333") double tau,
        @DefaultValue("0.10") double drawProbability,
        @DefaultValue("0.75") double minWeight,
        @DefaultValue("5") double goalCap,
        @DefaultValue("0.40") double shareCap) {

    RatingParametersConfig {
        require(Double.isFinite(initialMean), "initial-mean must be finite");
        require(positive(initialSigma * initialSigma) && initialSigma > 0, "initial-sigma must give finite positive variance");
        require(positive(beta * beta) && beta > 0, "beta must give finite positive performance variance");
        require(tau >= 0 && Double.isFinite(tau * tau), "tau must give finite nonnegative drift variance");
        require(drawProbability > 0 && drawProbability < 1, "draw-probability must be between 0 and 1 (exclusive)");
        require(minWeight > 0 && minWeight <= 1, "min-weight must be in (0, 1]");
        require(positive(goalCap), "goal-cap must be finite and positive");
        require(shareCap > 0 && shareCap <= 1, "share-cap must be in (0, 1]");
        require(Double.isFinite(initialSigma * initialSigma + tau * tau), "initial drift-adjusted variance must be finite");
    }

    String classicVersion() {
        return version(initialMean, initialSigma, beta, tau, drawProbability);
    }

    String goalMarginVersion() {
        return classicVersion() + ":" + version(minWeight, goalCap, shareCap);
    }

    private static String version(double... values) {
        return Arrays.stream(values).mapToObj(Double::toHexString).collect(Collectors.joining(":"));
    }

    private static boolean positive(double value) {
        return Double.isFinite(value) && value > 0;
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException("app.player-power: " + message);
        }
    }
}
