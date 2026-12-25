package dev.example.ecosystem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class RegionGridTest {

    private final UUID world = UUID.randomUUID();

    @Test
    void areaCoversTheWholeRadiusSquare() {
        // 8-chunk regions (128 blocks); a center well inside region (0, 0)
        // with a small radius stays inside that single region.
        assertEquals(new RegionArea(world, 0, 0, 0, 0),
                RegionGrid.areaAround(world, 64, 64, 16, 8));
    }

    @Test
    void areaSpansMultipleRegionsNearABoundary() {
        // Region edge length is 128 blocks; from the middle of region (0, 0),
        // a radius of 100 reaches one region over on every side.
        RegionArea area = RegionGrid.areaAround(world, 64, 64, 100, 8);
        assertEquals(new RegionArea(world, -1, 1, -1, 1), area);
        assertTrue(area.contains(new RegionKey(world, 1, -1)));
        assertFalse(area.contains(new RegionKey(world, 2, 0)));
        assertFalse(area.contains(new RegionKey(world, 0, -2)));
        assertFalse(area.contains(new RegionKey(UUID.randomUUID(), 0, 0)));
    }

    @Test
    void zeroRadiusIsJustTheOneRegion() {
        assertEquals(new RegionArea(world, 2, 2, -3, -3),
                RegionGrid.areaAround(world, 2 * 128 + 5, -3 * 128 + 5, 0, 8));
    }

    /** Listing every region used to overflow to none here, and to exhaust memory below that. */
    @Test
    void aHugeSpawnProtectionStillCoversSpawn() {
        RegionArea area = RegionGrid.areaAround(world, 1000, -1000, Integer.MAX_VALUE, 8);
        assertTrue(area.contains(new RegionKey(world, 7, -8)));
        assertTrue(area.contains(new RegionKey(world, 100_000, -100_000)));
    }
}
