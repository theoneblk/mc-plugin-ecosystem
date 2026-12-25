package dev.example.ecosystem.config;

import dev.example.ecosystem.domain.ResourceKind;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.ConfigException;
import dev.example.worldcore.api.ConfigFile;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginConfigTest {

    private static final Path BUNDLED = Path.of("src/main/resources/config.yml");

    private static ConfigFile.Loaded<PluginConfig> load(String yaml) throws ConfigException {
        try {
            return ConfigFile.parse(yaml, Files.readString(BUNDLED), PluginConfig::example, PluginConfig::read);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PluginConfig parse(String yaml) throws ConfigException {
        return load(yaml).settings();
    }

    private static List<String> errors(String yaml) {
        return assertThrows(ConfigException.class, () -> parse(yaml)).errors();
    }

    @Test
    void theBundledFileAndAnEmptyOneAreFine() throws Exception {
        assertEquals(List.of(), load(Files.readString(BUNDLED)).warnings());
        assertEquals(List.of(), load("").warnings());
    }

    @Test
    void brokenYamlIsAnErrorInsteadOfTheDefaults() {
        List<String> errors = errors("global:\n  ignored-worlds: [lobby]\nresources:\n\tbad: 1\n");
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).startsWith("not valid YAML"), errors.get(0));
    }

    @Test
    void valuesOfTheWrongTypeAreErrors() {
        assertTrue(errors("resources: {world-effects: {crops: {enabled: \"false\"}}}").get(0)
                .contains("resources.world-effects.crops.enabled must be true or false"));
        assertTrue(errors("global: {ignored-worlds: lobby}").get(0).contains("must be a list"));
        assertTrue(errors("resources: {definitions: {fish: false}}").get(0)
                .contains("must be a section"));
        assertEquals(1, errors("resources: {ore-regeneration: {ores: {unobtainium: {weight: 1}}}}").size());
        assertTrue(errors("resources: {ore-regeneration: {ores: {iron: {min-y: low}}}}").get(0)
                .contains("min-y must be a number"));
    }

    @Test
    void everyProblemIsReportedAtOnce() {
        List<String> errors = errors("global: {region: {size-chunks: 0}}\n"
                + "resources: {world-effects: {trees: {spacing: 0}}, objectives: {experience: -1}}");
        assertEquals(3, errors.size(), errors.toString());
    }

    @Test
    void unknownKeysAreOnlyWarnedAboutOnce() throws Exception {
        ConfigFile.Loaded<PluginConfig> config = load("resources: {scarcty: {enabled: false, threshold: 0.1}}");
        assertEquals(1, config.warnings().size());
        assertTrue(config.warnings().get(0).startsWith("resources.scarcty "));
        assertTrue(config.settings().settings().scarcityEnabled());
    }

    @Test
    void acceptedKeysMissingFromTheBundledFileAreKnown() throws Exception {
        ConfigFile.Loaded<PluginConfig> config = load("resources:\n"
                + "  definitions: {forest: {scarcity: false}}\n"
                + "  scarcity: {message: 404}\n"
                + "  ore-regeneration: {ores: {iron: {retention: 0.5, min-y: 0, max-y: 10}}}\n"
                + "  habitat: {biomes: {other: {fish: 2}, river: {soil: 0.5}}}\n");
        assertEquals(List.of(), config.warnings());
        assertEquals("404", config.settings().settings().scarcityMessage());
    }

    @Test
    void removedHabitatEntriesCountAsOne() throws Exception {
        Map<BiomeGroup, Map<ResourceKind, Double>> multipliers = parse(
                "resources: {habitat: {biomes: {ocean: {forest: 0.5}}}}").environment().multipliers();
        assertEquals(Map.of(ResourceKind.FOREST, 0.5), multipliers.get(BiomeGroup.OCEAN));
        assertTrue(multipliers.get(BiomeGroup.PLAINS).isEmpty());
        assertFalse(parse("").environment().multipliers().get(BiomeGroup.PLAINS).isEmpty());
    }

    @Test
    void neighborAndPlayerSettingsAreValidated() throws Exception {
        assertEquals(2, errors("resources: {neighbors: {recovery-bonus: -1, resources: [cheese]}}\n"
                + "players: {entry-notices: {cooldown-minutes: 5}}").size());
        // The removed cooldown key from older config files is ignored, not an error.
        assertDoesNotThrow(() -> parse("players: {entry-notices: {cooldown-minutes: -5}}"));
        assertFalse(parse("resources: {neighbors: {enabled: false}}").environment().neighbors()
                .affects(ResourceKind.FISH));
        assertTrue(parse("").environment().neighbors().affects(ResourceKind.FISH));
    }

    @Test
    void objectiveSettingsAreValidated() throws Exception {
        assertTrue(errors("resources: {objectives: {reward-to: everyone}}").get(0)
                .contains("reward-to must be helpers or present"));
        assertEquals(1, errors("resources: {objectives: {automatic: {target-percent: 0}}}").size());
        assertTrue(parse("").objectiveRewards().helpersOnly());
        assertFalse(parse("").objectiveRewards().automatic());
        assertFalse(parse("resources: {objectives: {reward-to: present}}")
                .objectiveRewards().helpersOnly());
    }
}
