package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;

public record RegionSummary(RegionKey key, ResourceKind kind, double fraction, Status status) {
}
