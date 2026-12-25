package dev.example.ecosystem.domain;

/** Classifies a health fraction (quantity / capacity) into a {@link Status}. */
public final class HealthPolicy {

    private static final double RECOVERY_MARGIN = 0.05;

    private HealthPolicy() {
    }

    public static Status classify(double fraction, ResourceParams params) {
        if (fraction < params.depletedBelow()) {
            return Status.DEPLETED;
        }
        if (fraction < params.strainedBelow()) {
            return Status.STRAINED;
        }
        return Status.HEALTHY;
    }

    /**
     * Like {@link #classify}, but an improvement over {@code previous} (may be
     * null) needs health to be a margin above the threshold.
     */
    public static Status classifyAfter(Status previous, double fraction, ResourceParams params) {
        Status plain = classify(fraction, params);
        if (previous == null || plain.ordinal() >= previous.ordinal()) {
            return plain;
        }
        // Never so wide that full health could not count as healthy.
        double margin = Math.min(RECOVERY_MARGIN, (1.0 - params.strainedBelow()) / 2);
        Status cautious = classify(fraction - margin, params);
        return cautious.ordinal() < previous.ordinal() ? cautious : previous;
    }
}
