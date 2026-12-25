package dev.example.ecosystem.domain;

import java.util.UUID;

/** A rectangle of regions, bounds inclusive. However large, it costs nothing to keep. */
public record RegionArea(UUID world, int minRx, int maxRx, int minRz, int maxRz) {

    public boolean contains(RegionKey key) {
        return key.world().equals(world)
                && key.rx() >= minRx && key.rx() <= maxRx
                && key.rz() >= minRz && key.rz() <= maxRz;
    }
}
