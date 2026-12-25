package dev.example.ecosystem.domain;

import java.util.Map;

/** Ore regeneration configuration. Ores absent from {@code limits} never regenerate. */
public record OreSettings(
        boolean enabled,
        boolean recordOriginals,
        boolean censusOnMine,
        Placement placement,
        double cooldownMinutes,
        int maxBlocksPerRun,
        Map<OreType, Limit> limits
) {

    /** Where a regeneration lands. {@code EXACT} only uses spots mined since tracking began. */
    public enum Placement { RANDOM, EXACT, MIXED }

    /** retention of 0 disables the ore outright: every regeneration target is then 0. */
    public record Limit(double retention, int minY, int maxY) {
        public Limit {
            if (!(retention >= 0 && retention < 1)) {
                throw new IllegalArgumentException("retention must be in [0, 1)");
            }
            if (minY > maxY) {
                throw new IllegalArgumentException("min-y must not exceed max-y");
            }
        }
    }

    public OreSettings {
        limits = Map.copyOf(limits);
    }

    public static OreSettings disabled() {
        return new OreSettings(false, true, false, Placement.RANDOM, 4320, 8, Map.of());
    }

    public long cooldownMillis() {
        return (long) (cooldownMinutes * 60_000L);
    }
}
