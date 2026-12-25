package dev.example.ecosystem.world;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.OreService;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrePlacerTest {

    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());

    /** Four coal blocks were mined at x = 1 to 4; two of them are due. */
    private void mineTunnel() {
        OreService ores = new OreService(new OreSettings(true, true, true,
                OreSettings.Placement.EXACT, 0, 8,
                Map.of(OreType.COAL, new OreSettings.Limit(0.5, 0, 192))), 8);
        when(fake.plugin.ores()).thenReturn(ores);
        ChunkRef chunk = new ChunkRef(fake.id, 0, 0);
        ores.beginCensus(chunk);
        ores.completeCensus(chunk, Map.of(OreType.COAL, 4), 0);
        for (int x = 1; x <= 4; x++) {
            fake.set(x, 20, 5, Material.AIR);
            ores.blockRemoved(new BlockPos(fake.id, x, 20, 5), OreType.COAL, "STONE");
        }
    }

    @Test
    void oreNeverAppearsWhereSomebodyStands() {
        mineTunnel();
        OrePlacer placer = new OrePlacer(fake.plugin);
        for (int x = 1; x <= 4; x++) {
            fake.occupied.add(new FakeWorld.Pos(x, 20, 5));
        }
        placer.run();
        assertEquals(0, fake.find(Material.COAL_ORE).size());

        // The spots were kept, and one person does not hold up the others.
        fake.occupied.clear();
        FakeWorld.Pos standing = new FakeWorld.Pos(1, 20, 5);
        fake.occupied.add(standing);
        placer.run();
        assertEquals(2, fake.find(Material.COAL_ORE).size());
        assertFalse(fake.find(Material.COAL_ORE).contains(standing));
    }

    @Test
    void aSpotInAnUnloadedChunkDoesNotHoldUpTheOthers() {
        OreService ores = new OreService(new OreSettings(true, true, true,
                OreSettings.Placement.EXACT, 0, 8,
                Map.of(OreType.COAL, new OreSettings.Limit(0.5, 0, 192))), 8);
        when(fake.plugin.ores()).thenReturn(ores);
        ChunkRef unloaded = new ChunkRef(fake.id, 7, 7);
        fake.unloaded.add(unloaded);
        ChunkRef loaded = new ChunkRef(fake.id, 0, 0);
        for (ChunkRef chunk : new ChunkRef[] {unloaded, loaded}) {
            ores.beginCensus(chunk);
            ores.completeCensus(chunk, Map.of(OreType.COAL, 1), 0);
        }
        fake.set(1, 20, 5, Material.AIR);
        BlockPos far = new BlockPos(fake.id, 7 * 16, 20, 7 * 16);
        ores.blockRemoved(far, OreType.COAL, "STONE");
        ores.blockRemoved(new BlockPos(fake.id, 1, 20, 5), OreType.COAL, "STONE");
        new OrePlacer(fake.plugin).run();
        assertEquals(1, fake.find(Material.COAL_ORE).size());
        assertEquals(far, ores.peekMinedSpot(fake.region, OreType.COAL).pos());
    }

    /** Each used to take one of the turns, so ore near players could wait for hours. */
    @Test
    void oreDueInUnloadedRegionsDoesNotHoldUpTheRest() {
        mineTunnel();
        OreService ores = fake.plugin.ores();
        for (int i = 1; i <= 200; i++) {
            ChunkRef far = new ChunkRef(fake.id, i * 8, 0);
            ores.beginCensus(far);
            ores.completeCensus(far, Map.of(OreType.COAL, 4), 0);
            for (int x = 0; x < 4; x++) {
                ores.blockRemoved(new BlockPos(fake.id, i * 128 + x, 20, 5), OreType.COAL, "STONE");
            }
        }
        new OrePlacer(fake.plugin).run();
        assertEquals(2, fake.find(Material.COAL_ORE).size());
        verify(fake.plugin, never()).regrowthWorld(new RegionKey(fake.id, 1, 0));
    }

    /** Random placement with a Y range outside the world must end, not spin on the main thread. */
    @Test
    void randomPlacementEndsWhenOreRangeIsOutsideTheWorld() {
        OreService ores = new OreService(new OreSettings(true, true, true,
                OreSettings.Placement.RANDOM, 0, 8,
                Map.of(OreType.COAL, new OreSettings.Limit(0.5, -100, -80))), 8);
        when(fake.plugin.ores()).thenReturn(ores);
        ChunkRef chunk = new ChunkRef(fake.id, 0, 0);
        ores.beginCensus(chunk);
        ores.completeCensus(chunk, Map.of(OreType.COAL, 4), 0);
        for (int x = 1; x <= 4; x++) {
            fake.set(x, 20, 5, Material.AIR);
            ores.blockRemoved(new BlockPos(fake.id, x, 20, 5), OreType.COAL, "STONE");
        }
        assertTimeoutPreemptively(Duration.ofSeconds(5), new OrePlacer(fake.plugin)::run);
        assertEquals(0, fake.find(Material.COAL_ORE).size());
    }
}
