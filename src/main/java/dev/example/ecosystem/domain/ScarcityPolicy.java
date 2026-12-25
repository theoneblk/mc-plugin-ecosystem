package dev.example.ecosystem.domain;

/**
 * Optional gameplay consequence: when a resource is scarce, some harvest
 * attempts fail. Disabled by default in the configuration.
 */
public final class ScarcityPolicy {

    private ScarcityPolicy() {
    }

    /** Chance in [0, 1] that a harvest attempt is suppressed at this health. */
    public static double suppressionChance(double fraction, double threshold) {
        if (!(threshold > 0) || fraction >= threshold) {
            return 0.0;
        }
        return Math.min(1.0, Math.max(0.0, 1.0 - fraction / threshold));
    }

    /** @param roll a uniform random number in [0, 1) */
    public static boolean shouldSuppress(double fraction, double threshold, double roll) {
        return roll < suppressionChance(fraction, threshold);
    }
}
