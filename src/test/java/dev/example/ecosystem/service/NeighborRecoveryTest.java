package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.EnvironmentSettings;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeighborRecoveryTest {

    private static final long DAY = 86_400_000L;
    private final UUID world = UUID.randomUUID();
    private final RegionKey center = new RegionKey(world, 0, 0);

    private EcosystemService service(double bonus) {
        EcosystemService service = new EcosystemService(EcosystemSettings.defaults());
        service.updateEnvironment(new EnvironmentSettings(false, Map.of(), 0.25, 0.2, List.of(),
                new EnvironmentSettings.Neighbors(bonus, Set.of(ResourceKind.FISH))));
        service.setFraction(center, ResourceKind.FISH, 0.3, 0);
        return service;
    }

    private void drainNeighbors(EcosystemService service, int count) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if ((dx != 0 || dz != 0) && count-- > 0) {
                    service.setFraction(new RegionKey(world, dx, dz), ResourceKind.FISH, 0.1, 0);
                }
            }
        }
    }

    @Test
    void everyHealthyNeighborAddsItsShare() {
        EcosystemService service = service(0.4);
        assertEquals(1.4, service.neighborFactor(center, ResourceKind.FISH), 1e-9);
        assertEquals(1.0, service.neighborFactor(center, ResourceKind.FOREST), 1e-9);
        drainNeighbors(service, 2);
        assertEquals(1.3, service.neighborFactor(center, ResourceKind.FISH), 1e-9);
        drainNeighbors(service, 8);
        assertEquals(1.0, service.neighborFactor(center, ResourceKind.FISH), 1e-9);
    }

    @Test
    void healthySurroundingsSpeedRecoveryUp() {
        EcosystemService healthy = service(0.4);
        EcosystemService drained = service(0.4);
        drainNeighbors(drained, 8);
        double with = healthy.fraction(center, ResourceKind.FISH, DAY);
        double without = drained.fraction(center, ResourceKind.FISH, DAY);
        assertTrue(with > without);
        assertEquals(service(0).fraction(center, ResourceKind.FISH, DAY), without, 1e-9);
    }
}
