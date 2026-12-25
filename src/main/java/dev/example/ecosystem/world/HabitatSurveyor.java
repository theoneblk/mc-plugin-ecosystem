package dev.example.ecosystem.world;

import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.OptionalDouble;

/** Samples the surface of a region's loaded chunks. Never loads chunks. */
public final class HabitatSurveyor {

    private HabitatSurveyor() {
    }

    /** The share of the sampled surface that is water, or empty if no chunk of the region is loaded. */
    public static OptionalDouble waterShare(World world, RegionKey key, int sizeChunks) {
        int samples = 0;
        int water = 0;
        int minX = RegionGrid.minBlock(key.rx(), sizeChunks);
        int minZ = RegionGrid.minBlock(key.rz(), sizeChunks);
        for (int cx = 0; cx < sizeChunks; cx++) {
            for (int cz = 0; cz < sizeChunks; cz++) {
                int x = minX + cx * 16 + 8;
                int z = minZ + cz * 16 + 8;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                Block top = world.getHighestBlockAt(x, z, HeightMap.WORLD_SURFACE);
                water += top.getType() == Material.WATER ? 1 : 0;
                samples++;
            }
        }
        return samples == 0 ? OptionalDouble.empty() : OptionalDouble.of((double) water / samples);
    }
}
