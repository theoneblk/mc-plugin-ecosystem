package dev.example.ecosystem.domain;

import dev.example.worldcore.api.BiomeGroup;
import java.util.List;
import java.util.Locale;

/** When wildlife returns to a region, and which species suit its biome. */
public final class HerdPolicy {

    private HerdPolicy() {
    }

    /** Herds return to regions that were hunted but are past the strained stage. */
    public static boolean shouldReturn(double fraction, double strainedBelow) {
        return fraction >= strainedBelow && fraction < 1.0;
    }

    /** Entity type names. Empty where grazing animals do not live. */
    public static List<String> species(String biomeKey) {
        String key = biomeKey.toLowerCase(Locale.ROOT);
        return switch (BiomeGroup.of(key)) {
            case PLAINS -> List.of("COW", "SHEEP", "PIG", "CHICKEN");
            case FOREST -> key.contains("taiga") || key.contains("grove")
                    ? List.of("SHEEP", "RABBIT", "FOX")
                    : List.of("PIG", "COW", "SHEEP", "CHICKEN");
            case JUNGLE -> List.of("PIG", "CHICKEN");
            case SWAMP -> List.of("PIG", "CHICKEN");
            case SNOW -> List.of("RABBIT");
            case MOUNTAIN -> List.of("SHEEP", "GOAT");
            case OCEAN, RIVER, DESERT, NETHER, END, OTHER -> List.of();
        };
    }
}
