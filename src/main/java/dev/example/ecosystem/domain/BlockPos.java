package dev.example.ecosystem.domain;

import java.util.UUID;

public record BlockPos(UUID world, int x, int y, int z) {
    public ChunkRef chunk() {
        return new ChunkRef(world, x >> 4, z >> 4);
    }
}
