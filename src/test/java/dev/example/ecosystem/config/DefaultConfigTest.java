package dev.example.ecosystem.config;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.EnvironmentSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.worldcore.api.ConfigException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The config.yml shipped in the jar must pass the plugin's own validation. */
class DefaultConfigTest {

    private static final long DAY = 86_400_000L;

    private final YamlConfiguration config =
            YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
    private final RegionKey key = new RegionKey(UUID.randomUUID(), 0, 0);

    @Test
    void everySectionLoads() {
        assertDoesNotThrow(() -> ConfigLoader.load(config));
        assertDoesNotThrow(() -> ConfigLoader.loadOre(config));
        assertDoesNotThrow(() -> ConfigLoader.loadEnvironment(config));
    }

    @Test
    void scarcityAppliesToTheResourcesThatHaveAnEffect() throws ConfigException {
        EcosystemSettings settings = ConfigLoader.load(config);
        assertTrue(settings.scarcityApplies(ResourceKind.FISH));
        assertTrue(settings.scarcityApplies(ResourceKind.WILDLIFE));
        assertTrue(settings.scarcityApplies(ResourceKind.SOIL));
        config.set("resources.definitions.soil.scarcity", false);
        assertFalse(ConfigLoader.load(config).scarcityApplies(ResourceKind.SOIL));
    }

    @Test
    void worldEffectsMatchTheCodeDefaults() throws ConfigException {
        config.set("resources.world-effects.crops.enabled", false); // a server owner's choice
        assertEquals(WorldEffects.defaults(), ConfigLoader.loadWorldEffects(config));
        config.set("resources.world-effects.trees.spacing", 0);
        assertThrows(ConfigException.class, () -> ConfigLoader.loadWorldEffects(config));
    }

    @Test
    void forestOnlyRecoversThroughTrees() throws ConfigException {
        EcosystemService service = service();
        service.recordHarvest(key, ResourceKind.FOREST, 750, 0);
        assertEquals(0.5, service.fraction(key, ResourceKind.FOREST, 30 * DAY), 1e-9);
        service.recordRecovery(key, ResourceKind.FOREST, 150, 30 * DAY);
        assertEquals(0.6, service.fraction(key, ResourceKind.FOREST, 30 * DAY), 1e-9);
    }

    @Test
    void losingPlantsAloneCanMakeWildlifeScarce() throws ConfigException {
        EcosystemService service = service();
        service.recordHarvest(key, ResourceKind.WILDLIFE, 1, 0);
        for (int day = 0; day < 90; day++) {
            service.setFraction(key, ResourceKind.VEGETATION, 0, day * DAY);
            service.tick(day * DAY, 10);
        }
        assertTrue(service.fraction(key, ResourceKind.WILDLIFE, 90 * DAY)
                < service.settings().scarcityThreshold());
    }

    /** Harvests spread over a few hours each day, for 60 days; returns the lowest health. */
    private double lowestHealth(ResourceKind kind, int perDay) throws ConfigException {
        EcosystemService service = service();
        double lowest = 1;
        for (int day = 0; day < 60; day++) {
            for (int hour = 0; hour < 4; hour++) {
                long now = day * DAY + hour * 3_600_000L;
                service.recordHarvest(key, kind, perDay / 4.0, now);
                lowest = Math.min(lowest, service.fraction(key, kind, now));
            }
        }
        return lowest;
    }

    @Test
    void oneActivePlayerDoesNotExhaustARegionButFourDo() throws ConfigException {
        Map<ResourceKind, Integer> onePlayer = Map.of(ResourceKind.FISH, 100,
                ResourceKind.WILDLIFE, 20, ResourceKind.VEGETATION, 200, ResourceKind.SOIL, 1500);
        for (Map.Entry<ResourceKind, Integer> e : onePlayer.entrySet()) {
            assertTrue(lowestHealth(e.getKey(), e.getValue()) > 0.3, e.getKey() + " one player");
            assertTrue(lowestHealth(e.getKey(), 4 * e.getValue()) < 0.3, e.getKey() + " four");
        }
    }

    @Test
    void missingKeysUseTheBundledValues() throws ConfigException {
        YamlConfiguration old = new YamlConfiguration();
        old.setDefaults(config); // what JavaPlugin.getConfig() does
        old.set("resources.ore-regeneration.placement", "mixed");
        old.set("resources.definitions.fish.capacity", 50);
        assertEquals(config.getBoolean("resources.ore-regeneration.enabled"),
                ConfigLoader.loadOre(old).enabled());
        assertEquals(ConfigLoader.loadOre(config).cooldownMillis(),
                ConfigLoader.loadOre(old).cooldownMillis());
        assertEquals(ConfigLoader.loadOre(config).limits(), ConfigLoader.loadOre(old).limits());
        assertEquals(ConfigLoader.loadWorldEffects(config), ConfigLoader.loadWorldEffects(old));
        assertEquals(ConfigLoader.loadObjectiveRewards(config),
                ConfigLoader.loadObjectiveRewards(old));
        assertEquals(ConfigLoader.loadEnvironment(config), ConfigLoader.loadEnvironment(old));
        assertEquals(50, ConfigLoader.load(old).params(ResourceKind.FISH).capacity());
        assertEquals(ConfigLoader.load(config).params(ResourceKind.SOIL),
                ConfigLoader.load(old).params(ResourceKind.SOIL));
    }

    private EcosystemService service() throws ConfigException {
        EcosystemService service = new EcosystemService(ConfigLoader.load(config));
        EnvironmentSettings environment = ConfigLoader.loadEnvironment(config);
        service.updateEnvironment(environment);
        return service;
    }
}
