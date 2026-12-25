package dev.example.ecosystem.domain;

/** How much bare ground a region should show for the health of its plants. */
public final class GroundPolicy {

    private GroundPolicy() {
    }

    /** 0 at or above the strained threshold, rising to {@code max} at zero health. */
    public static int barePatches(double fraction, double strainedBelow, int max) {
        if (!(strainedBelow > 0) || fraction >= strainedBelow) {
            return 0;
        }
        return (int) Math.round(max * (1.0 - Math.max(0.0, fraction) / strainedBelow));
    }
}
