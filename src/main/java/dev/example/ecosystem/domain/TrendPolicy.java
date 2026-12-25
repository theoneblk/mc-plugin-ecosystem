package dev.example.ecosystem.domain;

/** Compares two health fractions and reports the direction of change. */
public final class TrendPolicy {

    private TrendPolicy() {
    }

    /**
     * @param threshold smallest absolute change in health fraction that counts
     *                  as movement; smaller changes are reported as stable
     */
    public static Trend classify(double olderFraction, double newerFraction, double threshold) {
        double delta = newerFraction - olderFraction;
        if (delta > threshold) {
            return Trend.RISING;
        }
        if (delta < -threshold) {
            return Trend.FALLING;
        }
        return Trend.STABLE;
    }
}
