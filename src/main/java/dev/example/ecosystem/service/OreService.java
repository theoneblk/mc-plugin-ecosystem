package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.OrePolicy;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.OreState;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.storage.ExtraData;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Original-ore accounting and regeneration limits. Bukkit-free, main thread only. */
public final class OreService {

    /** A regeneration (or the rest of one) that is ready to be placed. */
    public record Due(RegionKey region, OreType ore, int blocks) {
    }

    private record Id(RegionKey region, OreType ore) {
    }

    private record MinedSpotChange(OreType ore, String host, boolean present) {
    }

    /** A spot known to have held ore, and the natural rock it was mined out of. */
    public record MinedSpot(BlockPos pos, String host) {
    }

    /** Caps memory per region/ore if exact/mixed placement never catches up with mining. */
    private static final int MAX_TRACKED_SPOTS_PER_ORE = 1024;

    private OreSettings settings;
    private final int regionSize;
    private final Map<Id, OreState> states = new HashMap<>();
    private final Map<RegionKey, Set<ChunkRef>> chunks = new HashMap<>();
    private final Set<ChunkRef> counting = new HashSet<>();
    private final Set<BlockPos> placed = new HashSet<>();
    private final Map<Id, Deque<MinedSpot>> minedSpots = new HashMap<>();

    private final Set<Id> dirtyStates = new HashSet<>();
    private final List<ChunkRef> newChunks = new ArrayList<>();
    private final Map<BlockPos, Boolean> placedChanges = new HashMap<>();
    private final Map<BlockPos, MinedSpotChange> minedSpotChanges = new LinkedHashMap<>();

    public OreService(OreSettings settings, int regionSize) {
        this.settings = settings;
        this.regionSize = regionSize;
    }

    public OreSettings settings() {
        return settings;
    }

    public void updateSettings(OreSettings fresh) {
        this.settings = fresh;
    }

    public void restore(ExtraData data) {
        for (ExtraData.Ore row : data.ores()) {
            states.put(new Id(row.region(), row.ore()), row.state());
        }
        for (ChunkRef chunk : data.chunks()) {
            addChunk(chunk);
        }
        for (ExtraData.Placed row : data.placed()) {
            placed.add(row.pos());
        }
        for (ExtraData.MinedSpot row : data.minedSpots()) {
            trackSpot(row.pos(), row.ore(), row.host());
        }
    }

    /** True if the chunk's original ore is known (or being counted right now). */
    public boolean isCounted(ChunkRef chunk) {
        return counting.contains(chunk)
                || chunks.getOrDefault(chunk.region(regionSize), Set.of()).contains(chunk);
    }

    public Set<ChunkRef> countedChunks(RegionKey region) {
        return chunks.getOrDefault(region, Set.of());
    }

    /** Call when a brand-new chunk is snapshotted. False if it is already known. */
    public boolean beginCensus(ChunkRef chunk) {
        return !isCounted(chunk) && counting.add(chunk);
    }

    public void completeCensus(ChunkRef chunk, Map<OreType, Integer> found, long now) {
        if (!counting.remove(chunk)) {
            return;
        }
        addChunk(chunk);
        newChunks.add(chunk);
        RegionKey region = chunk.region(regionSize);
        found.forEach((ore, count) -> {
            OreState s = state(region, ore);
            // The cooldown clock starts the moment the ore is first known about.
            long regenAt = s.original() == 0 ? now : s.regenAt();
            put(new Id(region, ore), new OreState(s.original() + count,
                    s.remaining() + count, s.used(), s.pending(), regenAt));
        });
    }

    /** Player-placed blocks in {@code chunk}, which a census must not count. */
    public Set<BlockPos> placedIn(ChunkRef chunk) {
        Set<BlockPos> out = new HashSet<>();
        for (BlockPos pos : placed) {
            if (pos.chunk().equals(chunk)) {
                out.add(pos);
            }
        }
        return out;
    }

    /** A player put host rock down; it only matters where ore can regenerate. */
    public void blockPlaced(BlockPos pos) {
        if (isCounted(pos.chunk()) && placed.add(pos)) {
            placedChanges.put(pos, true);
        }
    }

    /** A player put down a block that must be told apart from natural ones anywhere (logs, ore). */
    public void trackPlaced(BlockPos pos) {
        if (placed.add(pos)) {
            placedChanges.put(pos, true);
        }
    }

    public boolean isPlayerPlaced(BlockPos pos) {
        return placed.contains(pos);
    }

    /** A block was destroyed. {@code ore} (and {@code host}) are null when it was not an ore. */
    public void blockRemoved(BlockPos pos, OreType ore, String host) {
        if (placed.remove(pos)) {
            placedChanges.put(pos, false);
            return; // player-placed blocks never count
        }
        if (ore == null || !isCounted(pos.chunk())) {
            return;
        }
        RegionKey region = pos.chunk().region(regionSize);
        OreState s = state(region, ore);
        // Mining does not affect the regeneration clock: it is time-based, not activity-based.
        put(new Id(region, ore), new OreState(s.original(), s.remaining() - 1, s.used(),
                s.pending(), s.regenAt()));
        if (settings.placement() != OreSettings.Placement.RANDOM) {
            OreSettings.Limit limit = settings.limits().get(ore);
            // No point remembering a spot a fully decayed region will never regenerate into.
            // While the chunk is still being counted the original is not known yet.
            if (limit != null && limit.retention() > 0 && (counting.contains(pos.chunk())
                    || OrePolicy.target(s.original(), limit.retention(), s.used() + 1) > 0)) {
                trackSpot(pos, ore, host);
                minedSpotChanges.put(pos, new MinedSpotChange(ore, host, true));
            }
        }
    }

    /** Adds a mined spot to the in-memory queue, evicting the oldest if it is full. */
    private void trackSpot(BlockPos pos, OreType ore, String host) {
        RegionKey region = pos.chunk().region(regionSize);
        Deque<MinedSpot> queue = minedSpots.computeIfAbsent(new Id(region, ore), k -> new ArrayDeque<>());
        if (queue.size() >= MAX_TRACKED_SPOTS_PER_ORE) {
            MinedSpot evicted = queue.pollFirst();
            if (evicted != null) {
                minedSpotChanges.put(evicted.pos(), new MinedSpotChange(ore, evicted.host(), false));
            }
        }
        queue.addLast(new MinedSpot(pos, host));
    }

    /** Next candidate spot for {@code exact}/{@code mixed} placement, without consuming it. */
    public MinedSpot peekMinedSpot(RegionKey region, OreType ore) {
        Deque<MinedSpot> queue = minedSpots.get(new Id(region, ore));
        return queue == null ? null : queue.peekFirst();
    }

    /** Consumes a spot returned by {@link #peekMinedSpot}, whether or not it was usable. */
    public void takeMinedSpot(RegionKey region, OreType ore, BlockPos pos) {
        Deque<MinedSpot> queue = minedSpots.get(new Id(region, ore));
        MinedSpot head = queue == null ? null : queue.peekFirst();
        if (head != null && head.pos().equals(pos)) {
            queue.pollFirst();
            minedSpotChanges.put(pos, new MinedSpotChange(ore, head.host(), false));
        }
    }

    /** Moves a spot that cannot be used right now behind the others. */
    public void postponeMinedSpot(RegionKey region, OreType ore, BlockPos pos) {
        Deque<MinedSpot> queue = minedSpots.get(new Id(region, ore));
        MinedSpot head = queue == null ? null : queue.peekFirst();
        if (head != null && head.pos().equals(pos)) {
            queue.addLast(queue.pollFirst());
        }
    }

    /** Keeps player-placed markers attached to blocks moved by pistons. */
    public void blocksMoved(Map<BlockPos, BlockPos> moves) {
        List<BlockPos> arriving = new ArrayList<>();
        moves.forEach((from, to) -> {
            if (placed.remove(from)) {
                placedChanges.put(from, false);
                arriving.add(to);
            }
        });
        arriving.forEach(to -> {
            placed.add(to);
            placedChanges.put(to, true);
        });
    }

    public List<Due> due(long now) {
        List<Due> out = new ArrayList<>();
        if (!settings.enabled()) {
            return out;
        }
        states.forEach((id, s) -> {
            OreSettings.Limit limit = settings.limits().get(id.ore());
            if (limit == null) {
                return;
            }
            if (s.pending() > 0) {
                out.add(new Due(id.region(), id.ore(), s.pending()));
                return;
            }
            // A start far in the future means the clock was wrong; it must not block ore for long.
            if (Math.abs(now - s.regenAt()) < settings.cooldownMillis()) {
                return;
            }
            // Keeps asking at the same n until a regeneration actually happens; once the
            // decay reaches 0 here, it stays 0 for every n after, so this id is done for good.
            int add = OrePolicy.target(s.original(), limit.retention(), s.used() + 1)
                    - Math.max(0, s.remaining());
            if (add > 0) {
                out.add(new Due(id.region(), id.ore(), add));
            }
        });
        return out;
    }

    /** Records blocks actually placed. A regeneration is only used up if count &gt; 0. */
    public void regenerated(Due due, int count, long now) {
        if (count <= 0) {
            return;
        }
        Id id = new Id(due.region(), due.ore());
        OreState s = state(due.region(), due.ore());
        boolean starting = s.pending() == 0;
        put(id, new OreState(s.original(), s.remaining() + count,
                starting ? s.used() + 1 : s.used(),
                Math.max(0, due.blocks() - count),
                // Restart the cooldown clock once a new regeneration begins.
                starting ? now : s.regenAt()));
    }

    /** Ores with known originals in a region, for the dashboard. */
    public Map<OreType, OreState> view(RegionKey region) {
        Map<OreType, OreState> out = new EnumMap<>(OreType.class);
        for (OreType ore : OreType.values()) {
            OreState s = states.get(new Id(region, ore));
            if (s != null && s.original() > 0) {
                out.put(ore, s);
            }
        }
        return out;
    }

    public OreState state(RegionKey region, OreType ore) {
        return states.getOrDefault(new Id(region, ore), OreState.EMPTY);
    }

    /** Moves pending changes into {@code into}. */
    public void drain(ExtraData into) {
        for (Id id : dirtyStates) {
            into.ores().add(new ExtraData.Ore(id.region(), id.ore(), states.get(id)));
        }
        into.chunks().addAll(newChunks);
        placedChanges.forEach((pos, present) ->
                into.placed().add(new ExtraData.Placed(pos, present)));
        minedSpotChanges.forEach((pos, change) -> into.minedSpots().add(
                new ExtraData.MinedSpot(pos, change.ore(), change.host(), change.present())));
        dirtyStates.clear();
        newChunks.clear();
        placedChanges.clear();
        minedSpotChanges.clear();
    }

    public void requeue(ExtraData failed) {
        failed.ores().forEach(row -> dirtyStates.add(new Id(row.region(), row.ore())));
        newChunks.addAll(failed.chunks());
        // Newer changes to the same block win over the failed ones.
        failed.placed().forEach(row -> placedChanges.putIfAbsent(row.pos(), row.present()));
        failed.minedSpots().forEach(row -> minedSpotChanges.putIfAbsent(row.pos(),
                new MinedSpotChange(row.ore(), row.host(), row.present())));
    }

    private void addChunk(ChunkRef chunk) {
        chunks.computeIfAbsent(chunk.region(regionSize), k -> new HashSet<>()).add(chunk);
    }

    private void put(Id id, OreState state) {
        states.put(id, state);
        dirtyStates.add(id);
    }
}
