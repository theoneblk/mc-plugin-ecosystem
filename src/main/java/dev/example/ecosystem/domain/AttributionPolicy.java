package dev.example.ecosystem.domain;

/** Decides whether a player action counts as natural resource consumption. */
public final class AttributionPolicy {

    private AttributionPolicy() {
    }

    public static boolean shouldRecord(boolean worldIgnored, boolean gameModeIgnored) {
        return !worldIgnored && !gameModeIgnored;
    }
}
