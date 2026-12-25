package dev.example.ecosystem.domain;

import java.util.Locale;
import java.util.Optional;

/** Which sapling belongs in a biome, and how many it needs in order to grow. */
public final class TreePolicy {

    /**
     * @param sapling material name
     * @param width   saplings per side: 2 for species that only grow from a 2x2
     */
    public record Tree(String sapling, int width) {
    }

    private static final String[] TREELESS = {
        "ocean", "river", "beach", "shore", "desert", "mushroom", "ice_spikes", "peaks",
        "nether", "crimson", "warped", "basalt", "soul_sand", "end", "void", "cave", "deep_dark"
    };

    private TreePolicy() {
    }

    /**
     * Empty where trees do not naturally grow. Order matters: more specific
     * keys (e.g. {@code dark_forest}) come before generic ones.
     */
    public static Optional<Tree> forBiome(String biomeKey) {
        String key = biomeKey.toLowerCase(Locale.ROOT);
        for (String treeless : TREELESS) {
            if (key.equals(treeless) || key.startsWith(treeless + "_")
                    || key.endsWith("_" + treeless) || key.contains("_" + treeless + "_")) {
                return Optional.empty();
            }
        }
        if (key.contains("badlands") && !key.contains("wooded")) {
            return Optional.empty();
        }
        if (key.contains("dark_forest")) {
            return Optional.of(new Tree("DARK_OAK_SAPLING", 2));
        }
        if (key.contains("pale_garden")) {
            return Optional.of(new Tree("PALE_OAK_SAPLING", 2));
        }
        if (key.contains("mangrove")) {
            return Optional.of(new Tree("MANGROVE_PROPAGULE", 1));
        }
        if (key.contains("birch")) {
            return Optional.of(new Tree("BIRCH_SAPLING", 1));
        }
        if (key.contains("savanna")) {
            return Optional.of(new Tree("ACACIA_SAPLING", 1));
        }
        if (key.contains("cherry")) {
            return Optional.of(new Tree("CHERRY_SAPLING", 1));
        }
        if (key.contains("jungle")) {
            return Optional.of(new Tree("JUNGLE_SAPLING", 1));
        }
        if (key.contains("taiga") || key.contains("grove")
                || key.contains("snowy") || key.contains("frozen")) {
            return Optional.of(new Tree("SPRUCE_SAPLING", 1));
        }
        return Optional.of(new Tree("OAK_SAPLING", 1));
    }
}
