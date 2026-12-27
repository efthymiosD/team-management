package com.decoupledx.teammanagement.playerprofile.domain.port;

public record RatingEstimateDataValue(double mean, double variance) {

    public RatingEstimateDataValue {
        if (!Double.isFinite(mean) || !Double.isFinite(variance) || variance <= 0) {
            throw new IllegalArgumentException("A rating needs a finite mean and finite positive variance");
        }
    }

    public double sigma() {
        return Math.sqrt(variance);
    }
}
