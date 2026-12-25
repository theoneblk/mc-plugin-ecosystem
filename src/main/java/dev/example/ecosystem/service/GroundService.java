package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.storage.ExtraData;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Remembers which grass blocks Ecosystem turned into coarse dirt, so exactly
 * those can be turned back. Bukkit-free, main thread only.
 */
public final class GroundService {

    private final int regionSize;
    private final Map<RegionKey, Set<BlockPos>> bare = new HashMap<>();
    private final Map<BlockPos, Boolean> changes = new HashMap<>();

    public GroundService(int regionSize) {
        this.regionSize = regionSize;
    }

    public void restore(ExtraData data) {
        data.bareGround().forEach(row -> patches(row.pos()).add(row.pos()));
    }

    public void add(BlockPos pos) {
        if (patches(pos).add(pos)) {
            changes.put(pos, true);
        }
    }

    public void remove(BlockPos pos) {
        RegionKey region = pos.chunk().region(regionSize);
        Set<BlockPos> set = bare.get(region);
        if (set != null && set.remove(pos)) {
            changes.put(pos, false);
            if (set.isEmpty()) {
                bare.remove(region);
            }
        }
    }

    public int count(RegionKey region) {
        return bare.getOrDefault(region, Set.of()).size();
    }

    /** A copy, so callers can remove patches while iterating. */
    public List<BlockPos> in(RegionKey region) {
        return List.copyOf(bare.getOrDefault(region, Set.of()));
    }

    public Set<RegionKey> regions() {
        return Set.copyOf(bare.keySet());
    }

    public void drain(ExtraData into) {
        changes.forEach((pos, present) ->
                into.bareGround().add(new ExtraData.BareGround(pos, present)));
        changes.clear();
    }

    public void requeue(ExtraData failed) {
        failed.bareGround().forEach(row -> changes.putIfAbsent(row.pos(), row.present()));
    }

    private Set<BlockPos> patches(BlockPos pos) {
        return bare.computeIfAbsent(pos.chunk().region(regionSize), k -> new LinkedHashSet<>());
    }
}
