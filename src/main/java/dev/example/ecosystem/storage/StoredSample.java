package dev.example.ecosystem.storage;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceSample;

public record StoredSample(RegionKey key, ResourceKind kind, ResourceSample sample) {
}
