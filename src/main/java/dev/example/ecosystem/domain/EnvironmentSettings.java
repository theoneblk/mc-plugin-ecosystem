package dev.example.ecosystem.domain;

import dev.example.worldcore.api.BiomeGroup;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Capacity multipliers by biome and water, and links between resources. */
public record EnvironmentSettings(
        boolean habitatEnabled,
        Map<BiomeGroup, Map<ResourceKind, Double>> multipliers,
        double referenceWater,
        double minWaterMultiplier,
        List<Dependency> dependencies,
        Neighbors neighbors
) {

    /**
     * Healthy regions next door speed up recovery.
     *
     * @param bonus extra growth when all surrounding regions are healthy; 0 turns this off
     */
    public record Neighbors(double bonus, Set<ResourceKind> resources) {

        /** The eight regions around one, diagonals included. */
        public static final int COUNT = 8;

        public static final Neighbors NONE = new Neighbors(0, Set.of());

        public Neighbors {
            if (!(bonus >= 0 && bonus <= 10)) {
                throw new IllegalArgumentException("recovery-bonus must be between 0 and 10");
            }
            resources = Set.copyOf(resources);
        }

        public boolean affects(ResourceKind kind) {
            return bonus > 0 && resources.contains(kind);
        }

        /** Growth multiplier with {@code healthy} of the surrounding regions healthy. */
        public double factor(int healthy) {
            return 1.0 + bonus * healthy / COUNT;
        }
    }

    public enum Effect { CAPACITY, RECOVERY }

    /** {@code resource} suffers as {@code on} declines, by up to {@code strength}. */
    public record Dependency(ResourceKind resource, ResourceKind on, Effect effect,
                             double strength) {
        public Dependency {
            if (resource == on || !(strength >= 0 && strength < 1)) {
                throw new IllegalArgumentException(
                        "needs two different resources and a strength in [0, 1)");
            }
        }
    }

    public EnvironmentSettings {
        multipliers = Map.copyOf(multipliers);
        dependencies = List.copyOf(dependencies);
    }

    public static EnvironmentSettings none() {
        return new EnvironmentSettings(false, Map.of(), 0.25, 0.2, List.of(), Neighbors.NONE);
    }

    public double capacityMultiplier(ResourceKind kind, Habitat habitat) {
        if (!habitatEnabled || habitat == null) {
            return 1.0;
        }
        double m = multipliers.getOrDefault(habitat.biome(), Map.of()).getOrDefault(kind, 1.0);
        if (kind == ResourceKind.FISH) {
            m *= Math.max(minWaterMultiplier, Math.min(1.5, habitat.water() / referenceWater));
        }
        return m;
    }
}
