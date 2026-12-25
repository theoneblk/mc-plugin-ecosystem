package dev.example.ecosystem.worldcore;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.testing.FakeWorldCore;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionCellsTest {

    private static final int SIZE = 8;
    private static final int CELL = 16 * SIZE;

    private final UUID world = UUID.randomUUID();
    private final FakeWorldCore core = new FakeWorldCore();
    private final RegionCells cells = new RegionCells(core, SIZE);

    private Region put(String name, int minX, int minZ, int maxX, int maxZ) {
        Region region = region(name, minX, minZ, maxX, maxZ);
        core.putRegion(region);
        return region;
    }

    private Region region(String name, int minX, int minZ, int maxX, int maxZ) {
        return new Region(UUID.randomUUID(), world, false, name, new Key("worldcore", "forest"),
                "worldcore", new Box(minX, 0, minZ, maxX, 255, maxZ), 0, 0L);
    }

    /** Middle column of a cell, worked out independently of RegionGrid. */
    private static int centre(int cell) {
        return cell * CELL + CELL / 2 - 1;
    }

    @Test
    void cellsAreTheOnesWhoseMiddleColumnIsInsideTheRegion() {
        Region ashen = put("Ashen", 0, 0, 255, 127);
        assertEquals(Set.of(new RegionKey(world, 0, 0), new RegionKey(world, 1, 0)),
                new HashSet<>(cells.of(ashen)));
    }

    @Test
    void theEdgeCellBelongsToTheRegionThatHoldsItsMiddle() {
        // Cell (0, 0) spans x 0..127 but its middle column, 63, lies in Birch.
        Region ashen = put("Ashen", -300, -200, 49, 99);
        Region birch = put("Birch", 50, -200, 400, 99);
        assertEquals(List.of(), cells.of(ashen).stream()
                .filter(cell -> cell.rx() == 0).toList());
        assertTrue(cells.of(birch).contains(new RegionKey(world, 0, 0)));
    }

    @Test
    void agreesWithABruteForceCheckIncludingNegativeCoordinates() {
        Region ashen = put("Ashen", -300, -200, 49, 99);
        Region birch = put("Birch", 50, -200, 400, 99);
        Region cedar = put("Cedar", -300, 100, 400, 300);
        Region deep = put("Deep", -700, -700, -400, -500);
        for (Region region : List.of(ashen, birch, cedar, deep)) {
            Set<RegionKey> expected = new HashSet<>();
            for (int rx = -7; rx <= 6; rx++) {
                for (int rz = -7; rz <= 6; rz++) {
                    RegionKey cell = new RegionKey(world, rx, rz);
                    Region owner = core.baseRegion(world, centre(rx), centre(rz)).orElse(null);
                    if (owner != null && owner.id().equals(region.id())) {
                        expected.add(cell);
                    }
                }
            }
            List<RegionKey> actual = cells.of(region);
            assertEquals(expected, new HashSet<>(actual), region.name());
            assertEquals(expected.size(), actual.size(), region.name() + " has no duplicates");
        }
    }

    @Test
    void aChangedRegionIsScannedAgain() {
        Region before = put("Ashen", 0, 0, 127, 127);
        assertEquals(1, cells.of(before).size());
        Region after = new Region(before.id(), world, false, "Ashen", new Key("worldcore", "forest"),
                "worldcore", new Box(0, 0, 0, 255, 255, 127), 0, 0L);
        core.putRegion(after);
        assertEquals(2, cells.of(after).size());
        assertEquals(1, cells.of(before).size());
    }

    @Test
    void clearingForgetsTheCache() {
        Region ashen = put("Ashen", 0, 0, 127, 127);
        List<RegionKey> first = cells.of(ashen);
        cells.clear();
        assertEquals(first, cells.of(ashen));
    }
}
