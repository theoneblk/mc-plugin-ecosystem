package dev.example.ecosystem.domain;

import java.util.UUID;

public record ChunkRef(UUID world, int cx, int cz) {
    public RegionKey region(int sizeChunks) {
        return new RegionKey(world, Math.floorDiv(cx, sizeChunks), Math.floorDiv(cz, sizeChunks));
    }
}
