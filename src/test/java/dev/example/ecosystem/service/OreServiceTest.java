package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.*;
import dev.example.ecosystem.storage.ExtraData;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OreServiceTest {
    private static final long HOUR = 3_600_000L;
    private final UUID world = UUID.randomUUID();
    private final ChunkRef chunk = new ChunkRef(world, 0, 0);
    private final RegionKey region = chunk.region(8);

    private OreService service(int original) {
        return service(original, 0);
    }

    private OreService service(int original, long censusAt) {
        OreService s = new OreService(new OreSettings(true, true, false,
                OreSettings.Placement.RANDOM, 60, 8,
                Map.of(OreType.DIAMOND, new OreSettings.Limit(0.5, -64, 16))), 8);
        assertTrue(s.beginCensus(chunk));
        s.completeCensus(chunk, Map.of(OreType.DIAMOND, original), censusAt);
        return s;
    }

    private void mine(OreService s, int count) {
        for (int i = 0; i < count; i++) {
            s.blockRemoved(new BlockPos(world, i, 0, 0), OreType.DIAMOND, "STONE");
        }
    }

    @Test
    void regeneratesOnlyAfterTheCooldownElapses() {
        OreService s = service(5);
        assertTrue(s.due(0).isEmpty(), "nothing mined, nothing to add");
        mine(s, 5);
        assertTrue(s.due(0).isEmpty(), "cooldown has not elapsed yet");
        assertTrue(s.due(HOUR - 1).isEmpty());
        assertFalse(s.due(HOUR).isEmpty(), "cooldown elapsed, even though mining happened earlier");
    }

    @Test
    void aClockThatWasWronglyAheadDoesNotBlockRegeneration() {
        OreService s = service(5, 1000 * HOUR);
        mine(s, 5);
        assertFalse(s.due(0).isEmpty());
    }

    @Test
    void cooldownElapsesWhetherOrNotAnythingWasMined() {
        OreService s = service(5);
        // Nobody mines anything; the clock still runs from the census.
        long now = HOUR;
        assertTrue(s.due(now).isEmpty(), "nothing missing, so nothing is due");
        mine(s, 5);
        // The cooldown already elapsed while waiting, so regeneration fires immediately.
        assertFalse(s.due(now).isEmpty());
    }

    @Test
    void shrinksExponentiallyThenExhausts() {
        OreService s = service(5);
        long now = 0;
        int have = 5;
        for (int expected : new int[] {2, 1}) {
            mine(s, have);
            now += HOUR;
            OreService.Due due = s.due(now).get(0);
            assertEquals(expected, due.blocks());
            s.regenerated(due, due.blocks(), now);
            have = expected;
        }
        mine(s, have);
        assertTrue(s.due(now + HOUR).isEmpty(), "target has reached zero");
    }

    @Test
    void nothingPlacedKeepsTheRegeneration() {
        OreService s = service(10);
        mine(s, 10);
        s.regenerated(s.due(HOUR).get(0), 0, HOUR);
        assertEquals(0, s.state(region, OreType.DIAMOND).used());
        // Still due later: the failed attempt did not consume or reset anything.
        assertFalse(s.due(HOUR).isEmpty());
    }

    @Test
    void partialPlacementLeavesTheRestPending() {
        OreService s = service(10);
        mine(s, 10);
        s.regenerated(s.due(HOUR).get(0), 2, HOUR);
        assertEquals(1, s.state(region, OreType.DIAMOND).used());
        assertEquals(3, s.due(HOUR).get(0).blocks());
        s.regenerated(s.due(HOUR).get(0), 3, HOUR);
        assertEquals(1, s.state(region, OreType.DIAMOND).used());
        assertTrue(s.due(HOUR).isEmpty(), "cooldown restarted when this regeneration began");
    }

    @Test
    void ignoresPlayerPlacedAndUncountedChunks() {
        OreService s = service(5);
        BlockPos placed = new BlockPos(world, 1, 1, 1);
        s.blockPlaced(placed);
        s.blockRemoved(placed, OreType.DIAMOND, "STONE");
        s.blockRemoved(new BlockPos(world, 16, 1, 1), OreType.DIAMOND, "STONE");
        assertEquals(5, s.state(region, OreType.DIAMOND).remaining());
    }

    @Test
    void miningDuringAnInFlightCensusStillCountsCorrectly() {
        // Mirrors OreListener's census-on-mine path: beginCensus() runs, then
        // blocks are removed before completeCensus() reports what the
        // pre-removal snapshot found (which still includes those blocks).
        OreService s = new OreService(new OreSettings(true, true, true,
                OreSettings.Placement.RANDOM, 60, 8,
                Map.of(OreType.DIAMOND, new OreSettings.Limit(0.5, -64, 16))), 8);
        assertTrue(s.beginCensus(chunk));
        mine(s, 2);
        s.completeCensus(chunk, Map.of(OreType.DIAMOND, 5), 0);
        assertEquals(5, s.state(region, OreType.DIAMOND).original());
        assertEquals(3, s.state(region, OreType.DIAMOND).remaining());
    }

    @Test
    void exactPlacementTracksAndConsumesMinedSpots() {
        OreService s = new OreService(new OreSettings(true, true, false,
                OreSettings.Placement.EXACT, 60, 8,
                Map.of(OreType.DIAMOND, new OreSettings.Limit(0.5, -64, 16))), 8);
        assertTrue(s.beginCensus(chunk));
        s.completeCensus(chunk, Map.of(OreType.DIAMOND, 5), 0);
        BlockPos pos = new BlockPos(world, 3, 4, 5);
        s.blockRemoved(pos, OreType.DIAMOND, "DEEPSLATE");
        OreService.MinedSpot spot = s.peekMinedSpot(region, OreType.DIAMOND);
        assertEquals(pos, spot.pos());
        assertEquals("DEEPSLATE", spot.host());
        s.takeMinedSpot(region, OreType.DIAMOND, pos);
        assertNull(s.peekMinedSpot(region, OreType.DIAMOND));
    }

    @Test
    void randomPlacementDoesNotTrackMinedSpots() {
        OreService s = service(5); // default RANDOM placement
        mine(s, 1);
        assertNull(s.peekMinedSpot(region, OreType.DIAMOND));
    }

    @Test
    void survivesSaveAndRestore() {
        OreService s = service(5, 7);
        mine(s, 3);
        ExtraData saved = ExtraData.empty();
        s.drain(saved);
        OreService again = new OreService(s.settings(), 8);
        again.restore(saved);
        assertEquals(s.state(region, OreType.DIAMOND), again.state(region, OreType.DIAMOND));
        assertFalse(again.beginCensus(chunk));
    }

    @Test
    void mapsBlockNames() {
        assertEquals(OreType.IRON, OreType.fromBlock("DEEPSLATE_IRON_ORE").orElseThrow());
        assertEquals("DEEPSLATE_DIAMOND_ORE",
                OreType.DIAMOND.blockFor("DEEPSLATE").orElseThrow());
        assertTrue(OreType.DIAMOND.blockFor("NETHERRACK").isEmpty());
        assertEquals(49, OrePolicy.target(100, 0.7, 2));
    }

    @Test
    void hostForRecoversTheVariantBlockForNeeds() {
        // This is what exact placement relies on: the block at a mined spot is air by the
        // time it regenerates, so the variant must come from what hostFor captured earlier.
        assertEquals("DEEPSLATE", OreType.IRON.hostFor("DEEPSLATE_IRON_ORE"));
        assertEquals("STONE", OreType.IRON.hostFor("IRON_ORE"));
        assertEquals("NETHERRACK", OreType.NETHER_QUARTZ.hostFor("NETHER_QUARTZ_ORE"));
        assertEquals("DEEPSLATE_IRON_ORE",
                OreType.IRON.blockFor(OreType.IRON.hostFor("DEEPSLATE_IRON_ORE")).orElseThrow());
    }

    /** The block that triggers a census is mined before the region's original ore is known. */
    @Test
    void exactPlacementRemembersSpotsMinedDuringTheCensus() {
        OreService s = new OreService(new OreSettings(true, true, true,
                OreSettings.Placement.EXACT, 60, 8,
                Map.of(OreType.DIAMOND, new OreSettings.Limit(0.5, -64, 16))), 8);
        assertTrue(s.beginCensus(chunk));
        BlockPos pos = new BlockPos(world, 3, 4, 5);
        s.blockRemoved(pos, OreType.DIAMOND, "STONE");
        s.completeCensus(chunk, Map.of(OreType.DIAMOND, 5), 0);
        assertEquals(new OreService.MinedSpot(pos, "STONE"),
                s.peekMinedSpot(region, OreType.DIAMOND));
    }
}
