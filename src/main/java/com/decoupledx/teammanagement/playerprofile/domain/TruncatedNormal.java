package com.decoupledx.teammanagement.playerprofile.domain;

import org.apache.commons.numbers.gamma.Erfc;
import org.apache.commons.numbers.gamma.Erfcx;

final class TruncatedNormal {

    static final double SQRT_TWO = Math.sqrt(2);
    private static final double INVERSE_SQRT_TWO_PI = 1 / Math.sqrt(2 * Math.PI);
    private static final double TAIL_LOG_CUTOFF = 48;

    // Positive nodes and corresponding weights of the 8-point Gauss–Legendre rule on [-1, 1].
    private static final double[] NODES = {0.1834346424956498, 0.5255324099163290, 0.7966664774136267, 0.9602898564975363};
    private static final double[] WEIGHTS = {0.3626837833783620, 0.3137066458778873, 0.2223810344533745, 0.1012285362903763};

    private TruncatedNormal() {
    }

    static double cdf(double x) {
        return 0.5 * Erfc.value(-x / SQRT_TWO);
    }

    static NormalMoments above(double lower) {
        if (lower > 5) {
            return rightTail(lower, Double.POSITIVE_INFINITY);
        }
        double mean = lower >= 0 ? 2 * INVERSE_SQRT_TWO_PI / Erfcx.value(lower / SQRT_TWO)
                : INVERSE_SQRT_TWO_PI * Math.exp(-0.5 * lower * lower) / cdf(-lower);
        return new NormalMoments(mean, Math.fma(-mean, mean - lower, 1));
    }

    static NormalMoments draw(double difference, double margin) {
        double center = Math.abs(difference);
        double lower = center - margin;
        NormalMoments positive;
        if (lower >= 0) {
            positive = rightTail(lower, 2 * margin);
        } else {
            NormalMoments relative = integrate(-margin, margin, center, 1);
            positive = new NormalMoments(center + relative.mean(), relative.variance());
        }
        return new NormalMoments(-Math.signum(difference) * positive.mean(), positive.variance());
    }

    private static NormalMoments rightTail(double lower, double width) {
        // Integrate the excess over the boundary, factoring out its density. Scaling keeps
        // the contributing interval resolvable even when both endpoint CDFs round to zero.
        double scale = Math.max(1, lower);
        double linear = lower / scale;
        double inverseScale = 1 / scale;
        double cutoff = (2 * TAIL_LOG_CUTOFF)
                / (linear + Math.hypot(linear, Math.sqrt(2 * TAIL_LOG_CUTOFF) * inverseScale));
        NormalMoments excess = integrate(0, Math.min(cutoff, width * scale), linear, inverseScale);
        return new NormalMoments(lower + excess.mean() * inverseScale,
                excess.variance() * inverseScale * inverseScale);
    }

    private static NormalMoments integrate(double from, double to, double linear, double inverseScale) {
        double width = to - from;
        int panels = Math.max(1, (int) Math.ceil(width / 2));
        double halfStep = 0.5 * (width / panels);
        double mass = 0;
        double first = 0;
        double second = 0;
        for (int panel = 0; panel < panels; panel++) {
            double midpoint = from + (2 * panel + 1) * halfStep;
            for (int node = 0; node < NODES.length; node++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    double x = midpoint + sign * halfStep * NODES[node];
                    double scaled = x * inverseScale;
                    double w = WEIGHTS[node] * Math.exp(-linear * x - 0.5 * scaled * scaled);
                    mass += w;
                    first += w * x;
                    second += w * x * x;
                }
            }
        }
        double mean = first / mass;
        return new NormalMoments(mean, Math.fma(-mean, mean, second / mass));
    }
}
