package dev.example.ecosystem.domain;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Validated, immutable configuration values. Built by the config loader. */
public record EcosystemSettings(
        int regionSizeChunks,
        Set<String> ignoredWorlds,
        Set<String> ignoredGameModes,
        int simTickIntervalSeconds,
        int regionsPerTick,
        double timeScale,
        double maxCatchupDays,
        double consumptionHalfLifeHours,
        int sampleIntervalMinutes,
        int retentionDays,
        int trendWindowHours,
        double trendThreshold,
        int flushIntervalSeconds,
        boolean scarcityEnabled,
        double scarcityThreshold,
        String scarcityMessage,
        Set<ResourceKind> scarcityResources,
        boolean alertsEnabled,
        Set<ResourceKind> alertResources,
        Map<ResourceKind, ResourceParams> resources
) {

    public EcosystemSettings {
        ignoredWorlds = Set.copyOf(ignoredWorlds);
        ignoredGameModes = Set.copyOf(ignoredGameModes);
        scarcityResources = Set.copyOf(scarcityResources);
        alertResources = Set.copyOf(alertResources);
        // EnumMap keeps a stable, declaration-ordered iteration for the dashboard.
        EnumMap<ResourceKind, ResourceParams> ordered = new EnumMap<>(ResourceKind.class);
        ordered.putAll(resources);
        resources = Collections.unmodifiableMap(ordered);
    }

    /** A small fixed configuration for tests; not the bundled config.yml. */
    public static EcosystemSettings defaults() {
        Map<ResourceKind, ResourceParams> params = new EnumMap<>(ResourceKind.class);
        params.put(ResourceKind.FISH,
                new ResourceParams(200, 0.35, 1.0, 0.05, 0.5, 0.15, 1.0));
        params.put(ResourceKind.FOREST,
                new ResourceParams(1500, 0.05, 1.0, 0.05, 0.5, 0.15, 1.0));
        return new EcosystemSettings(
                8, Set.of(), Set.of("CREATIVE", "SPECTATOR"),
                30, 50, 1.0, 30.0, 12.0,
                60, 7, 24, 0.02,
                30,
                false, 0.3, "Resources seem scarce in this area.", params.keySet(),
                true, params.keySet(),
                params);
    }

    public ResourceParams params(ResourceKind kind) {
        return resources.get(kind);
    }

    public boolean isEnabled(ResourceKind kind) {
        return resources.containsKey(kind);
    }

    public boolean alertsEnabled(ResourceKind kind) {
        return alertsEnabled && alertResources.contains(kind);
    }

    /** Whether low health of {@code kind} has gameplay consequences. */
    public boolean scarcityApplies(ResourceKind kind) {
        return scarcityEnabled && scarcityResources.contains(kind) && isEnabled(kind);
    }

    public boolean isWorldIgnored(String worldName) {
        return ignoredWorlds.contains(worldName);
    }

    public boolean isGameModeIgnored(String gameModeName) {
        return ignoredGameModes.contains(gameModeName.toUpperCase(Locale.ROOT));
    }

    public long sampleIntervalMillis() {
        return sampleIntervalMinutes * 60_000L;
    }

    public long retentionMillis() {
        return retentionDays * 86_400_000L;
    }

    public long trendWindowMillis() {
        return trendWindowHours * 3_600_000L;
    }

    public EcosystemSettings withRegionSizeChunks(int sizeChunks) {
        return new EcosystemSettings(
                sizeChunks, ignoredWorlds, ignoredGameModes,
                simTickIntervalSeconds, regionsPerTick, timeScale, maxCatchupDays,
                consumptionHalfLifeHours, sampleIntervalMinutes, retentionDays,
                trendWindowHours, trendThreshold, flushIntervalSeconds,
                scarcityEnabled, scarcityThreshold, scarcityMessage, scarcityResources,
                alertsEnabled, alertResources, resources);
    }
}
