package dev.example.ecosystem.storage;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceState;

public record StoredResource(RegionKey key, ResourceKind kind, ResourceState state) {
}
