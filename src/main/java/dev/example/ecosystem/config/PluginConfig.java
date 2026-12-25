package dev.example.ecosystem.config;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.EnvironmentSettings;
import dev.example.ecosystem.domain.ObjectiveRewards;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.PlayerSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.ConfigException;
import dev.example.worldcore.api.ConfigFile;
import org.bukkit.configuration.Configuration;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Everything read from config.yml. */
public record PluginConfig(
        EcosystemSettings settings,
        OreSettings ore,
        EnvironmentSettings environment,
        WorldEffects worldEffects,
        ObjectiveRewards objectiveRewards,
        PlayerSettings players,
        boolean sidebar
) {

    private interface Loader<T> {
        T load() throws ConfigException;
    }

    private static final String DEFINITIONS = "resources.definitions.";
    private static final String BIOMES = "resources.habitat.biomes.";
    private static final String ORES = "resources.ore-regeneration.ores.";

    /** Reads config.yml, creating it first if there is none. */
    public static ConfigFile.Loaded<PluginConfig> load(Plugin plugin) throws ConfigException {
        return ConfigFile.load(plugin, PluginConfig::example, PluginConfig::read);
    }

    static PluginConfig read(Configuration root, List<String> warnings) throws ConfigException {
        List<String> errors = new ArrayList<>();
        PluginConfig config = new PluginConfig(
                attempt(errors, () -> ConfigLoader.load(root)),
                attempt(errors, () -> ConfigLoader.loadOre(root)),
                attempt(errors, () -> ConfigLoader.loadEnvironment(root)),
                attempt(errors, () -> ConfigLoader.loadWorldEffects(root)),
                attempt(errors, () -> ConfigLoader.loadObjectiveRewards(root)),
                attempt(errors, () -> ConfigLoader.loadPlayers(root)),
                root.getBoolean("display.sidebar", false));
        if (!errors.isEmpty()) {
            throw new ConfigException(errors);
        }
        return config;
    }

    /** Settings that are accepted but not spelled out in the bundled file. */
    static Object example(String path, Configuration bundled) {
        if (path.startsWith(DEFINITIONS)) {
            String[] parts = path.substring(DEFINITIONS.length()).split("\\.");
            return parts.length == 2 && ResourceKind.fromId(parts[0]).isPresent()
                    && (parts[1].equals("alerts") || parts[1].equals("scarcity")) ? true : null;
        }
        if (path.startsWith(ORES)) {
            String[] parts = path.substring(ORES.length()).split("\\.");
            if (OreType.fromId(parts[0]).isEmpty()) {
                return ConfigFile.ANYTHING; // ConfigLoader reports the ore as an error
            }
            return parts.length == 2 && (parts[1].equals("min-y") || parts[1].equals("max-y")) ? 0 : null;
        }
        if (path.startsWith(BIOMES)) {
            String[] parts = path.substring(BIOMES.length()).split("\\.");
            if (!isBiome(parts[0])) {
                return null;
            }
            if (parts.length == 1) {
                return bundled; // any section will do
            }
            return parts.length == 2 && ResourceKind.fromId(parts[1]).isPresent() ? 1.0 : null;
        }
        return null;
    }

    private static boolean isBiome(String id) {
        return Arrays.stream(BiomeGroup.values())
                .anyMatch(biome -> biome.name().toLowerCase(Locale.ROOT).equals(id));
    }

    /** Collects the problems of every part, so they can all be fixed in one go. */
    private static <T> T attempt(List<String> errors, Loader<T> loader) {
        try {
            return loader.load();
        } catch (ConfigException e) {
            errors.addAll(e.errors());
            return null;
        }
    }
}
