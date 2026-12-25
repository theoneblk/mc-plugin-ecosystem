package dev.example.ecosystem.worldcore;

import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.WorldCore;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Maps Ecosystem cells to WorldCore base regions. A cell belongs to the base region that covers
 * the middle column of the cell, so every cell belongs to at most one region.
 *
 * <p>The cells of a region are cached by the {@link Region} itself: its bounds are part of its
 * equality, so a region that changed is scanned again. Main thread only.
 */
final class RegionCells {

    private final WorldCore core;
    private final int sizeChunks;
    private final Map<Region, List<RegionKey>> cells = new HashMap<>();

    RegionCells(WorldCore core, int sizeChunks) {
        this.core = core;
        this.sizeChunks = sizeChunks;
    }

    /** The cells of a base region, scanned once per distinct region. */
    List<RegionKey> of(Region region) {
        return cells.computeIfAbsent(region, this::scan);
    }

    /** The base region that owns a cell, judged by the cell's middle column. */
    Optional<Region> ownerOf(RegionKey cell) {
        return core.baseRegion(cell.world(),
                RegionGrid.centreBlock(cell.rx(), sizeChunks),
                RegionGrid.centreBlock(cell.rz(), sizeChunks));
    }

    void clear() {
        cells.clear();
    }

    /** Only the cells that the region's bounding box touches are looked at. */
    private List<RegionKey> scan(Region region) {
        Box bounds = region.bounds();
        int minRx = RegionGrid.regionCoord(bounds.minX(), sizeChunks);
        int maxRx = RegionGrid.regionCoord(bounds.maxX(), sizeChunks);
        int minRz = RegionGrid.regionCoord(bounds.minZ(), sizeChunks);
        int maxRz = RegionGrid.regionCoord(bounds.maxZ(), sizeChunks);
        List<RegionKey> out = new ArrayList<>();
        for (int rx = minRx; rx <= maxRx; rx++) {
            for (int rz = minRz; rz <= maxRz; rz++) {
                RegionKey cell = new RegionKey(region.world(), rx, rz);
                if (ownerOf(cell).map(Region::id).filter(region.id()::equals).isPresent()) {
                    out.add(cell);
                }
            }
        }
        return List.copyOf(out);
    }
}
