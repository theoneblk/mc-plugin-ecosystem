package dev.example.ecosystem.domain;

/**
 * Tunable parameters for one resource type.
 *
 * @param capacity               carrying capacity of one region (abstract units)
 * @param regenRatePerDay        intrinsic logistic growth rate per simulated day; 0 means
 *                               only real events in the world bring it back
 * @param harvestCost            units removed per harvest action (one catch, one log)
 * @param seedFraction           minimum fraction of capacity used as the regrowth
 *                               seed, so a fully depleted region can still recover
 * @param strainedBelow          health fraction below which a region is "strained"
 * @param depletedBelow          health fraction below which a region is "depleted"
 * @param disturbanceSensitivity how strongly recent harvesting slows regeneration
 */
public record ResourceParams(
        double capacity,
        double regenRatePerDay,
        double harvestCost,
        double seedFraction,
        double strainedBelow,
        double depletedBelow,
        double disturbanceSensitivity
) {

    public ResourceParams {
        if (!(capacity > 0)) {
            throw new IllegalArgumentException(
                    "capacity must be greater than 0 (was " + capacity + ")");
        }
        if (!(regenRatePerDay >= 0)) {
            throw new IllegalArgumentException(
                    "regen-rate-per-day must be 0 or more (was " + regenRatePerDay + ")");
        }
        if (!(harvestCost >= 0)) {
            throw new IllegalArgumentException(
                    "harvest-cost must be 0 or more (was " + harvestCost + ")");
        }
        if (!(seedFraction >= 0 && seedFraction < 1)) {
            throw new IllegalArgumentException(
                    "seed-fraction must be in [0, 1) (was " + seedFraction + ")");
        }
        if (!(depletedBelow >= 0 && depletedBelow < strainedBelow && strainedBelow <= 1)) {
            throw new IllegalArgumentException(
                    "thresholds must satisfy 0 <= depleted-below < strained-below <= 1 (was "
                            + depletedBelow + " and " + strainedBelow + ")");
        }
        if (!(disturbanceSensitivity >= 0)) {
            throw new IllegalArgumentException(
                    "disturbance-sensitivity must be 0 or more (was "
                            + disturbanceSensitivity + ")");
        }
    }

    public ResourceParams scaled(double capacityFactor, double rateFactor) {
        return new ResourceParams(capacity * capacityFactor, regenRatePerDay * rateFactor,
                harvestCost, seedFraction, strainedBelow, depletedBelow, disturbanceSensitivity);
    }
}
