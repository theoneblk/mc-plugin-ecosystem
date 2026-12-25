package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionKey;

import java.util.List;

public record RegionView(RegionKey key, List<ResourceView> resources) {
}
