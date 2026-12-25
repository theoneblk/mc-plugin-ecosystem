package dev.example.ecosystem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PoliciesTest {

    private final ResourceParams params = new ResourceParams(100, 0.4, 1.0, 0.05, 0.5, 0.15, 1.0);

    @Test
    void healthClassification() {
        assertEquals(Status.HEALTHY, HealthPolicy.classify(0.5, params));
        assertEquals(Status.STRAINED, HealthPolicy.classify(0.49, params));
        assertEquals(Status.STRAINED, HealthPolicy.classify(0.15, params));
        assertEquals(Status.DEPLETED, HealthPolicy.classify(0.14, params));
    }

    @Test
    void trendClassification() {
        assertEquals(Trend.RISING, TrendPolicy.classify(0.40, 0.50, 0.02));
        assertEquals(Trend.FALLING, TrendPolicy.classify(0.50, 0.40, 0.02));
        assertEquals(Trend.STABLE, TrendPolicy.classify(0.50, 0.51, 0.02));
    }

    @Test
    void scarcityChance() {
        assertEquals(0.0, ScarcityPolicy.suppressionChance(0.5, 0.3));
        assertEquals(0.0, ScarcityPolicy.suppressionChance(0.3, 0.3));
        assertEquals(0.5, ScarcityPolicy.suppressionChance(0.15, 0.3), 1e-9);
        assertEquals(1.0, ScarcityPolicy.suppressionChance(0.0, 0.3), 1e-9);
        assertEquals(0.0, ScarcityPolicy.suppressionChance(0.0, 0.0));
    }

    @Test
    void scarcityUsesRoll() {
        assertTrue(ScarcityPolicy.shouldSuppress(0.15, 0.3, 0.49));
        assertFalse(ScarcityPolicy.shouldSuppress(0.15, 0.3, 0.5));
        assertFalse(ScarcityPolicy.shouldSuppress(0.9, 0.3, 0.0));
    }

    @Test
    void attribution() {
        assertTrue(AttributionPolicy.shouldRecord(false, false));
        assertFalse(AttributionPolicy.shouldRecord(true, false));
        assertFalse(AttributionPolicy.shouldRecord(false, true));
    }

    @Test
    void regionGridUsesFloorDivisionForNegativeCoordinates() {
        assertEquals(0, RegionGrid.regionCoord(0, 8));
        assertEquals(0, RegionGrid.regionCoord(127, 8));
        assertEquals(1, RegionGrid.regionCoord(128, 8));
        assertEquals(-1, RegionGrid.regionCoord(-1, 8));
        assertEquals(-1, RegionGrid.regionCoord(-128, 8));
        assertEquals(-2, RegionGrid.regionCoord(-129, 8));
        assertEquals(-128, RegionGrid.minBlock(-1, 8));
        assertEquals(-1, RegionGrid.maxBlock(-1, 8));
        UUID world = UUID.randomUUID();
        assertEquals(new RegionKey(world, -1, 1), RegionGrid.keyAt(world, -5, 200, 8));
    }

    @Test
    void chartsRender() {
        assertEquals("\u2588\u2588\u2588\u2588\u2591\u2591\u2591\u2591\u2591\u2591", TextCharts.bar(0.4, 10));
        assertEquals("\u2591\u2591\u2591\u2591", TextCharts.bar(-3, 4));
        assertEquals("\u2588\u2588", TextCharts.bar(9, 2));
        assertEquals("\u2581\u2588", TextCharts.sparkline(List.of(0.0, 1.0)));
        assertEquals("", TextCharts.sparkline(List.of()));
    }

    @Test
    void parametersAreValidated() {
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceParams(0, 0.4, 1, 0.05, 0.5, 0.15, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceParams(100, 0.4, 1, 0.05, 0.1, 0.5, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceParams(100, 0.4, 1, 1.0, 0.5, 0.15, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceParams(100, 0.4, -1, 0.05, 0.5, 0.15, 1));
    }

    @Test
    void resourceIdsParse() {
        assertEquals(ResourceKind.FISH, ResourceKind.fromId(" Fish ").orElseThrow());
        assertTrue(ResourceKind.fromId("diamonds").isEmpty());
        assertTrue(ResourceKind.fromId(null).isEmpty());
    }

    @Test
    void settingsKeepDeclarationOrder() {
        List<ResourceKind> kinds = List.copyOf(EcosystemSettings.defaults().resources().keySet());
        assertEquals(List.of(ResourceKind.FISH, ResourceKind.FOREST), kinds);
        assertTrue(EcosystemSettings.defaults().isGameModeIgnored("creative"));
    }
}
