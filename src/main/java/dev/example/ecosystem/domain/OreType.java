package dev.example.ecosystem.domain;

import java.util.Locale;
import java.util.Optional;

/** Ore types. Stone and deepslate variants count as the same ore. */
public enum OreType {
    COAL(Dimension.STONE, 0, 192),
    COPPER(Dimension.STONE, -16, 112),
    IRON(Dimension.STONE, -64, 72),
    GOLD(Dimension.STONE, -64, 32),
    REDSTONE(Dimension.STONE, -64, 15),
    LAPIS(Dimension.STONE, -64, 64),
    DIAMOND(Dimension.STONE, -64, 16),
    EMERALD(Dimension.STONE, -16, 256),
    NETHER_QUARTZ(Dimension.NETHER, 10, 117),
    NETHER_GOLD(Dimension.NETHER, 10, 117),
    ANCIENT_DEBRIS(Dimension.NETHER, 8, 119);

    private enum Dimension { STONE, NETHER }

    private final Dimension dimension;
    private final int minY;
    private final int maxY;

    OreType(Dimension dimension, int minY, int maxY) {
        this.dimension = dimension;
        this.minY = minY;
        this.maxY = maxY;
    }

    public int minY() {
        return minY;
    }

    public int maxY() {
        return maxY;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<OreType> fromId(String raw) {
        for (OreType type : values()) {
            if (type.id().equalsIgnoreCase(raw)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    /** Maps a block material name to its ore type, if it is an ore. */
    public static Optional<OreType> fromBlock(String material) {
        if (material.equals("ANCIENT_DEBRIS")) {
            return Optional.of(ANCIENT_DEBRIS);
        }
        if (!material.endsWith("_ORE")) {
            return Optional.empty();
        }
        String base = material.substring(0, material.length() - 4);
        if (base.startsWith("DEEPSLATE_")) {
            base = base.substring("DEEPSLATE_".length());
        }
        return fromId(base);
    }

    /** The ore material to place into {@code host}, if this ore can live there. */
    public Optional<String> blockFor(String host) {
        if (dimension == Dimension.NETHER) {
            if (!host.equals("NETHERRACK")) {
                return Optional.empty();
            }
            return Optional.of(this == ANCIENT_DEBRIS ? name() : name() + "_ORE");
        }
        return switch (host) {
            case "STONE" -> Optional.of(name() + "_ORE");
            case "DEEPSLATE" -> Optional.of("DEEPSLATE_" + name() + "_ORE");
            default -> Optional.empty();
        };
    }

    /** The host block this ore's own material name was found in, e.g. DEEPSLATE_IRON_ORE -&gt; DEEPSLATE. */
    public String hostFor(String oreMaterial) {
        if (dimension == Dimension.NETHER) {
            return "NETHERRACK";
        }
        return oreMaterial.startsWith("DEEPSLATE_") ? "DEEPSLATE" : "STONE";
    }

    public static boolean isHost(String material) {
        return material.equals("STONE") || material.equals("DEEPSLATE")
                || material.equals("NETHERRACK");
    }
}
