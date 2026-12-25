package dev.example.ecosystem.world;

import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.WorldEffects;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs the placers against a fake world, which fails if a chunk would be loaded. */
class PlacersTest {

    private static final int RUNS = 400;

    /** Crop replanting is off here. */
    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());

    private static WorldEffects withCrops() {
        return new WorldEffects(8, true, 24, 4, true, true, 200, true, 2, 0.9, 0.1);
    }

    private static void run(Runnable placer) {
        for (int i = 0; i < RUNS; i++) {
            placer.run();
        }
    }

    private void harvest(FakeWorld target, ResourceKind kind, double units) {
        target.service.recordHarvest(target.region, kind, units, System.currentTimeMillis());
    }

    @Test
    void treesStopAtTheDailyLimitAndKeepTheirSpacing() {
        harvest(fake, ResourceKind.FOREST, 1000);
        run(new ForestPlacer(fake.plugin, block -> "forest"));
        List<FakeWorld.Pos> saplings = fake.find(Material.OAK_SAPLING);
        assertEquals(24, saplings.size());
        for (FakeWorld.Pos a : saplings) {
            for (FakeWorld.Pos b : saplings) {
                assertTrue(a.equals(b)
                        || Math.max(Math.abs(a.x() - b.x()), Math.abs(a.z() - b.z())) > 4);
            }
        }
    }

    @Test
    void treesCountedBeforeARestartAreNotPlantedAgain() {
        fake.dailyLimits.spend(
                fake.region, ResourceKind.FOREST, 20, System.currentTimeMillis());
        harvest(fake, ResourceKind.FOREST, 1000);
        run(new ForestPlacer(fake.plugin, block -> "forest"));
        assertEquals(4, fake.find(Material.OAK_SAPLING).size());
    }

    @Test
    void darkOakIsPlantedInWholeSquares() {
        harvest(fake, ResourceKind.FOREST, 1000);
        run(new ForestPlacer(fake.plugin, block -> "dark_forest"));
        assertEquals(24 * 4, fake.find(Material.DARK_OAK_SAPLING).size());
    }

    @Test
    void nothingIsPlantedNearBuildings() {
        for (int x = 0; x < 128; x += 8) {
            for (int z = 0; z < 128; z += 8) {
                fake.set(x, FakeWorld.GROUND + 1, z, Material.OAK_FENCE);
            }
        }
        harvest(fake, ResourceKind.FOREST, 1000);
        harvest(fake, ResourceKind.VEGETATION, 1400);
        run(new ForestPlacer(fake.plugin, block -> "forest"));
        run(new GroundCoverPlacer(fake.plugin));
        assertTrue(fake.find(Material.OAK_SAPLING).isEmpty());
        assertTrue(fake.find(Material.COARSE_DIRT).isEmpty());
    }

    @Test
    void healthyForestsAreLeftAlone() {
        harvest(fake, ResourceKind.FOREST, 5);
        run(new ForestPlacer(fake.plugin, block -> "forest"));
        assertTrue(fake.find(Material.OAK_SAPLING).isEmpty());
    }

    @Test
    void groundWearsAndExactlyThoseBlocksRecover() {
        fake.set(50, FakeWorld.GROUND, 50, Material.COARSE_DIRT); // natural, not ours
        harvest(fake, ResourceKind.VEGETATION, 1500);
        GroundCoverPlacer placer = new GroundCoverPlacer(fake.plugin);
        run(placer);
        int worn = fake.ground.count(fake.region);
        assertTrue(worn > 150 && worn <= 200, "worn " + worn);
        assertEquals(worn + 1, fake.find(Material.COARSE_DIRT).size());

        fake.service.recordRecovery(fake.region, ResourceKind.VEGETATION, 1500,
                System.currentTimeMillis());
        run(placer);
        assertEquals(0, fake.ground.count(fake.region));
        assertEquals(List.of(new FakeWorld.Pos(50, FakeWorld.GROUND, 50)),
                fake.find(Material.COARSE_DIRT));
    }

    private static void farm(FakeWorld target) {
        for (int x = 0; x < 128; x++) {
            for (int z = 0; z < 128; z++) {
                target.set(x, FakeWorld.GROUND, z,
                        x % 4 == 0 && z % 4 == 0 ? Material.WATER : Material.FARMLAND);
            }
        }
        for (int x = 2; x < 128; x += 4) {
            for (int z = 2; z < 128; z += 4) {
                target.set(x, FakeWorld.GROUND + 1, z, Material.WHEAT);
            }
        }
    }

    @Test
    void farmsAreNotTouchedWhenReplantingIsOff() {
        farm(fake);
        int wheat = fake.find(Material.WHEAT).size();
        harvest(fake, ResourceKind.SOIL, 1000);
        run(new CropPlacer(fake.plugin));
        assertEquals(wheat, fake.find(Material.WHEAT).size());
    }

    @Test
    void optionalReplantingCopiesTheFieldsCrop() {
        FakeWorld world = new FakeWorld(withCrops());
        farm(world);
        int wheat = world.find(Material.WHEAT).size();
        harvest(world, ResourceKind.SOIL, 1000);
        run(new CropPlacer(world.plugin));
        assertTrue(world.find(Material.WHEAT).size() > wheat);
        assertTrue(world.find(Material.CARROTS).isEmpty());
        assertFalse(world.blocks.containsValue(Material.BEETROOTS));
    }
}
