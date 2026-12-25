package dev.example.ecosystem.domain;

import java.util.UUID;

/** Maps block coordinates to square regions of {@code sizeChunks x sizeChunks} chunks. */
public final class RegionGrid {

    private static final int CHUNK = 16;

    private RegionGrid() {
    }

    public static int regionCoord(long blockCoord, int sizeChunks) {
        return (int) Math.floorDiv(blockCoord, CHUNK * sizeChunks);
    }

    public static RegionKey keyAt(UUID world, int blockX, int blockZ, int sizeChunks) {
        return new RegionKey(
                world,
                regionCoord(blockX, sizeChunks),
                regionCoord(blockZ, sizeChunks));
    }

    /** First block coordinate (inclusive) covered by a region coordinate. */
    public static int minBlock(int regionCoord, int sizeChunks) {
        return regionCoord * CHUNK * sizeChunks;
    }

    /** Last block coordinate (inclusive) covered by a region coordinate. */
    public static int maxBlock(int regionCoord, int sizeChunks) {
        return minBlock(regionCoord, sizeChunks) + CHUNK * sizeChunks - 1;
    }

    /**
     * The block column at the middle of a region: the floor of the mean of its first and last
     * columns. A cell belongs to the WorldCore region that covers this column.
     */
    public static int centreBlock(int regionCoord, int sizeChunks) {
        return (int) Math.floorDiv((long) minBlock(regionCoord, sizeChunks)
                + maxBlock(regionCoord, sizeChunks), 2L);
    }

    /** The regions whose bounds intersect the square of {@code radius} blocks around a point. */
    public static RegionArea areaAround(
            UUID world, int centerX, int centerZ, int radius, int sizeChunks) {
        return new RegionArea(world,
                regionCoord((long) centerX - radius, sizeChunks),
                regionCoord((long) centerX + radius, sizeChunks),
                regionCoord((long) centerZ - radius, sizeChunks),
                regionCoord((long) centerZ + radius, sizeChunks));
    }
}
