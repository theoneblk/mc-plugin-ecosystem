package dev.example.ecosystem.domain;

import java.util.UUID;

/** Identifies one simulation region: a world and a region-grid cell. */
public record RegionKey(UUID world, int rx, int rz) {
}
