package dev.example.ecosystem.config;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.EnvironmentSettings;
import dev.example.ecosystem.domain.ObjectiveRewards;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.PlayerSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.ConfigException;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads and validates config.yml. Missing keys fall back to the defaults in the
 * bundled config.yml (Bukkit merges them), and every problem is reported with
 * the key that caused it.
 */
public final class ConfigLoader {

    private ConfigLoader() {
    }

    // Getters on root are called without a fallback on purpose: Bukkit then uses
    // the bundled config.yml, while an explicit fallback would hide it.

    /** A section whose keys matter; a missing one is taken from the bundled config.yml. */
    private static ConfigurationSection section(ConfigurationSection root, String path) {
        Configuration defaults = root.getRoot() == null ? null : root.getRoot().getDefaults();
        return root.isSet(path) || defaults == null
                ? root.getConfigurationSection(path) : defaults.getConfigurationSection(path);
    }

    public static OreSettings loadOre(ConfigurationSection root) throws ConfigException {
        List<String> errors = new ArrayList<>();
        Map<OreType, OreSettings.Limit> limits = new EnumMap<>(OreType.class);
        ConfigurationSection ores = section(root, "resources.ore-regeneration.ores");
        for (String id : ores == null ? Set.<String>of() : ores.getKeys(false)) {
            OreType ore = OreType.fromId(id).orElse(null);
            ConfigurationSection s = ores.getConfigurationSection(id);
            if (ore == null || s == null) {
                errors.add("resources.ore-regeneration.ores." + id
                        + ": unknown ore or not a section");
                continue;
            }
            try {
                limits.put(ore, new OreSettings.Limit(s.getDouble("retention"),
                        s.getInt("min-y", ore.minY()), s.getInt("max-y", ore.maxY())));
            } catch (IllegalArgumentException e) {
                errors.add("resources.ore-regeneration.ores." + id + ": " + e.getMessage());
            }
        }
        double cooldown = root.getDouble("resources.ore-regeneration.cooldown-minutes");
        int perRun = root.getInt("resources.ore-regeneration.max-blocks-per-second");
        if (!(cooldown >= 0) || perRun < 1) {
            errors.add("resources.ore-regeneration: cooldown-minutes must be 0 or more and "
                    + "max-blocks-per-second at least 1");
        }
        String placementId = root.getString("resources.ore-regeneration.placement");
        OreSettings.Placement placement = placement(placementId);
        if (placement == null) {
            errors.add("resources.ore-regeneration.placement must be random, exact or mixed (was "
                    + placementId + ")");
        }
        if (!errors.isEmpty()) {
            throw new ConfigException(errors);
        }
        return new OreSettings(root.getBoolean("resources.ore-regeneration.enabled"),
                root.getBoolean("resources.ore-regeneration.record-originals"),
                root.getBoolean("resources.ore-regeneration.census-on-mine"),
                placement, cooldown, perRun, limits);
    }

    private static OreSettings.Placement placement(String id) {
        try {
            return OreSettings.Placement.valueOf(id.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static EnvironmentSettings loadEnvironment(ConfigurationSection root)
            throws ConfigException {
        List<String> errors = new ArrayList<>();
        Map<BiomeGroup, Map<ResourceKind, Double>> multipliers =
                new EnumMap<>(BiomeGroup.class);
        // Like ores, a listed section replaces the bundled one, so entries can be removed.
        ConfigurationSection biomes = section(root, "resources.habitat.biomes");
        for (BiomeGroup biome : BiomeGroup.values()) {
            Map<ResourceKind, Double> row = new EnumMap<>(ResourceKind.class);
            for (ResourceKind kind : ResourceKind.values()) {
                String path = biome.name().toLowerCase(Locale.ROOT) + "." + kind.id();
                if (biomes != null && biomes.isSet(path)) {
                    double value = biomes.getDouble(path);
                    if (!(value > 0)) {
                        errors.add("resources.habitat.biomes." + path + " must be greater than 0");
                    }
                    row.put(kind, value);
                }
            }
            multipliers.put(biome, row);
        }
        double reference = root.getDouble("resources.habitat.water.reference-share");
        double minimum = root.getDouble("resources.habitat.water.minimum-multiplier");
        if (!(reference > 0) || !(minimum > 0)) {
            errors.add("resources.habitat.water values must be greater than 0");
        }
        List<EnvironmentSettings.Dependency> dependencies = new ArrayList<>();
        for (Map<?, ?> entry : root.getMapList("resources.dependencies")) {
            try {
                dependencies.add(new EnvironmentSettings.Dependency(
                        ResourceKind.fromId(String.valueOf(entry.get("resource"))).orElseThrow(),
                        ResourceKind.fromId(String.valueOf(entry.get("on"))).orElseThrow(),
                        EnvironmentSettings.Effect.valueOf(
                                String.valueOf(entry.get("effect")).toUpperCase(Locale.ROOT)),
                        Double.parseDouble(String.valueOf(entry.get("strength")))));
            } catch (RuntimeException e) {
                errors.add("resources.dependencies: invalid entry " + entry);
            }
        }
        EnvironmentSettings.Neighbors neighbors = neighbors(root, errors);
        if (!errors.isEmpty()) {
            throw new ConfigException(errors);
        }
        return new EnvironmentSettings(root.getBoolean("resources.habitat.enabled"),
                multipliers, reference, minimum, dependencies, neighbors);
    }

    private static EnvironmentSettings.Neighbors neighbors(
            ConfigurationSection root, List<String> errors) {
        String base = "resources.neighbors.";
        Set<ResourceKind> kinds = new HashSet<>();
        for (String id : root.getStringList(base + "resources")) {
            ResourceKind.fromId(id).ifPresentOrElse(kinds::add,
                    () -> errors.add(base + "resources: unknown resource " + id));
        }
        try {
            EnvironmentSettings.Neighbors neighbors = new EnvironmentSettings.Neighbors(
                    root.getDouble(base + "recovery-bonus"), kinds);
            return root.getBoolean(base + "enabled") ? neighbors
                    : EnvironmentSettings.Neighbors.NONE;
        } catch (IllegalArgumentException e) {
            errors.add(base + e.getMessage());
            return EnvironmentSettings.Neighbors.NONE;
        }
    }

    public static PlayerSettings loadPlayers(ConfigurationSection root) throws ConfigException {
        String base = "players.";
        try {
            return new PlayerSettings(
                    root.getBoolean(base + "contributions.enabled"),
                    root.getBoolean(base + "entry-notices.enabled"));
        } catch (IllegalArgumentException e) {
            throw new ConfigException(List.of(base + e.getMessage()));
        }
    }

    public static WorldEffects loadWorldEffects(ConfigurationSection root) throws ConfigException {
        String base = "resources.world-effects.";
        try {
            return new WorldEffects(
                    root.getInt(base + "build-distance"),
                    root.getBoolean(base + "trees.enabled"),
                    root.getInt(base + "trees.per-region-per-day"),
                    root.getInt(base + "trees.spacing"),
                    root.getBoolean(base + "crops.enabled"),
                    root.getBoolean(base + "ground-cover.enabled"),
                    root.getInt(base + "ground-cover.max-bare-patches"),
                    root.getBoolean(base + "herds.enabled"),
                    root.getInt(base + "herds.per-region-per-day"),
                    root.getDouble(base + "healthy-fishing.above"),
                    root.getDouble(base + "healthy-fishing.bonus-chance"));
        } catch (IllegalArgumentException e) {
            throw new ConfigException(List.of(base + e.getMessage()));
        }
    }

    public static ObjectiveRewards loadObjectiveRewards(ConfigurationSection root)
            throws ConfigException {
        String base = "resources.objectives.";
        String rewardTo = root.getString(base + "reward-to");
        if (!"helpers".equalsIgnoreCase(rewardTo) && !"present".equalsIgnoreCase(rewardTo)) {
            throw new ConfigException(List.of(
                    base + "reward-to must be helpers or present (was " + rewardTo + ")"));
        }
        try {
            return new ObjectiveRewards(
                    root.getBoolean(base + "enabled"),
                    root.getDouble(base + "recovery-bonus"),
                    "helpers".equalsIgnoreCase(rewardTo),
                    root.getInt(base + "experience"),
                    root.getStringList(base + "commands"),
                    root.getDouble(base + "cooldown-hours"),
                    root.getBoolean(base + "automatic.enabled"),
                    root.getDouble(base + "automatic.target-percent") / 100.0);
        } catch (IllegalArgumentException e) {
            throw new ConfigException(List.of(base + e.getMessage()));
        }
    }

    public static EcosystemSettings load(ConfigurationSection root) throws ConfigException {
        List<String> errors = new ArrayList<>();

        int regionSize = root.getInt("global.region.size-chunks");
        if (regionSize < 1 || regionSize > 64) {
            errors.add("global.region.size-chunks must be between 1 and 64 (was "
                    + regionSize + ")");
        }

        int tickSeconds = root.getInt("global.simulation.tick-interval-seconds");
        if (tickSeconds < 1) {
            errors.add("global.simulation.tick-interval-seconds must be at least 1");
        }
        int regionsPerTick = root.getInt("global.simulation.regions-per-tick");
        if (regionsPerTick < 1) {
            errors.add("global.simulation.regions-per-tick must be at least 1");
        }
        double timeScale = root.getDouble("global.simulation.time-scale");
        if (!(timeScale > 0)) {
            errors.add("global.simulation.time-scale must be greater than 0");
        }
        double maxCatchup = root.getDouble("global.simulation.max-catchup-days");
        if (!(maxCatchup > 0)) {
            errors.add("global.simulation.max-catchup-days must be greater than 0");
        }
        double halfLife = root.getDouble("global.simulation.consumption-half-life-hours");
        if (!(halfLife > 0)) {
            errors.add("global.simulation.consumption-half-life-hours must be greater than 0");
        }

        int sampleMinutes = root.getInt("global.history.sample-interval-minutes");
        if (sampleMinutes < 1) {
            errors.add("global.history.sample-interval-minutes must be at least 1");
        }
        int retentionDays = root.getInt("global.history.retention-days");
        if (retentionDays < 1) {
            errors.add("global.history.retention-days must be at least 1");
        }
        int trendHours = root.getInt("global.history.trend-window-hours");
        if (trendHours < 1) {
            errors.add("global.history.trend-window-hours must be at least 1");
        }
        double trendPercent = root.getDouble("global.history.trend-threshold-percent");
        if (!(trendPercent >= 0 && trendPercent <= 100)) {
            errors.add("global.history.trend-threshold-percent must be between 0 and 100");
        }
        if (sampleMinutes >= 1 && trendHours >= 1 && retentionDays >= 1
                && trendHours > retentionDays * 24) {
            errors.add("global.history.trend-window-hours cannot exceed "
                    + "global.history.retention-days (trends would never have data)");
        }

        int flushSeconds = root.getInt("global.storage.flush-interval-seconds");
        if (flushSeconds < 1) {
            errors.add("global.storage.flush-interval-seconds must be at least 1");
        }

        boolean scarcityEnabled = root.getBoolean("resources.scarcity.enabled");
        double scarcityThreshold = root.getDouble("resources.scarcity.threshold");
        if (!(scarcityThreshold >= 0 && scarcityThreshold <= 1)) {
            errors.add("resources.scarcity.threshold must be between 0 and 1");
        }
        String scarcityMessage = root.getString("resources.scarcity.message");

        boolean alertsEnabled = root.getBoolean("resources.alerts.enabled");

        Set<String> ignoredWorlds = new HashSet<>(root.getStringList("global.ignored-worlds"));
        Set<String> ignoredModes = new HashSet<>();
        for (String mode : root.getStringList("global.tracking.ignored-game-modes")) {
            ignoredModes.add(mode.toUpperCase(Locale.ROOT));
        }

        Map<ResourceKind, ResourceParams> resources = new EnumMap<>(ResourceKind.class);
        Set<ResourceKind> alertResources = new HashSet<>();
        Set<ResourceKind> scarcityResources = new HashSet<>();
        for (ResourceKind kind : ResourceKind.values()) {
            String path = "resources.definitions." + kind.id();
            ConfigurationSection section = root.getConfigurationSection(path);
            if (section == null || !section.getBoolean("enabled", true)) {
                continue;
            }
            try {
                resources.put(kind, new ResourceParams(
                        section.getDouble("capacity"),
                        section.getDouble("regen-rate-per-day"),
                        section.getDouble("harvest-cost"),
                        section.getDouble("seed-fraction"),
                        section.getDouble("strained-below"),
                        section.getDouble("depleted-below"),
                        section.getDouble("disturbance-sensitivity")));
                if (section.getBoolean("alerts", true)) {
                    alertResources.add(kind);
                }
                if (section.getBoolean("scarcity", true)) {
                    scarcityResources.add(kind);
                }
            } catch (IllegalArgumentException e) {
                errors.add(path + ": " + e.getMessage());
            }
        }
        if (resources.isEmpty() && errors.isEmpty()) {
            errors.add("no resource is enabled; enable at least one under 'resources.definitions'");
        }

        if (!errors.isEmpty()) {
            throw new ConfigException(errors);
        }

        return new EcosystemSettings(
                regionSize, ignoredWorlds, ignoredModes,
                tickSeconds, regionsPerTick, timeScale, maxCatchup, halfLife,
                sampleMinutes, retentionDays, trendHours, trendPercent / 100.0,
                flushSeconds, scarcityEnabled, scarcityThreshold, scarcityMessage,
                scarcityResources,
                alertsEnabled, alertResources, resources);
    }
}
