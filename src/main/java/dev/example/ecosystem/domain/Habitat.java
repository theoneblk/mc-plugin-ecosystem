package dev.example.ecosystem.domain;

import dev.example.worldcore.api.BiomeGroup;

/** What a region looks like: the biome group WorldCore gives it, and the share of its surface that is water. */
public record Habitat(BiomeGroup biome, double water) {
}
