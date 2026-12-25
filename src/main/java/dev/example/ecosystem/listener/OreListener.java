package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.OreType;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.ExplosionResult;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.ChunkLoadEvent;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Counts original ore in new chunks and follows what happens to it. */
public final class OreListener implements Listener {

    private final EcosystemPlugin plugin;

    public OreListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onNewChunk(ChunkLoadEvent event) {
        World world = event.getWorld();
        if (!event.isNewChunk() || !plugin.ores().settings().recordOriginals()
                || Tracking.ignored(plugin, world)) {
            return;
        }
        ChunkRef ref = new ChunkRef(world.getUID(),
                event.getChunk().getX(), event.getChunk().getZ());
        startCensus(world, event.getChunk(), ref, Set::of);
    }

    /**
     * Begins a chunk's census if it hasn't started. The snapshot is taken now,
     * so a block mined right before this runs is still counted as original.
     *
     * @param findPlaced finds the player-placed blocks in the chunk, which are not original;
     *                   asked only if a census starts, because it looks through all of them
     */
    private void startCensus(
            World world, Chunk chunk, ChunkRef ref, Supplier<Set<BlockPos>> findPlaced) {
        if (!plugin.ores().beginCensus(ref)) {
            return;
        }
        Set<BlockPos> placed = findPlaced.get();
        // Snapshot on the main thread; the scan itself is pure and runs off it.
        ChunkSnapshot snapshot = chunk.getChunkSnapshot();
        int min = world.getMinHeight();
        int max = world.getMaxHeight();
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<OreType, Integer> found = count(snapshot, ref, min, max, placed);
            if (plugin.isEnabled()) {
                plugin.getServer().getScheduler().runTask(plugin,
                        () -> plugin.ores().completeCensus(ref, found, System.currentTimeMillis()));
            }
        });
    }

    private static Map<OreType, Integer> count(
            ChunkSnapshot snapshot, ChunkRef ref, int min, int max, Set<BlockPos> placed) {
        Map<OreType, Integer> found = new EnumMap<>(OreType.class);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = min; y < max; y++) {
                    OreType ore = Tracking.oreOf(snapshot.getBlockType(x, y, z));
                    if (ore != null && !placed.contains(new BlockPos(
                            ref.world(), (ref.cx() << 4) + x, y, (ref.cz() << 4) + z))) {
                        found.merge(ore, 1, Integer::sum);
                    }
                }
            }
        }
        return found;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (Tracking.oreOf(block.getType()) != null && !Tracking.ignored(plugin, block.getWorld())) {
            // Even in a chunk that is not counted yet: a later census must leave it out.
            plugin.ores().trackPlaced(Tracking.pos(block));
        } else if (OreType.isHost(block.getType().name())) {
            plugin.ores().blockPlaced(Tracking.pos(block));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        removed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        explode(event.getExplosionResult(), event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        explode(event.getExplosionResult(), event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        moved(event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        moved(event.getBlocks(), event.getDirection());
    }

    private void explode(ExplosionResult result, List<Block> blocks) {
        if (Tracking.destroysBlocks(result)) {
            blocks.forEach(this::removed);
        }
    }

    private void moved(List<Block> blocks, BlockFace direction) {
        Map<BlockPos, BlockPos> moves = new HashMap<>();
        blocks.forEach(b -> moves.put(Tracking.pos(b), Tracking.pos(b.getRelative(direction))));
        plugin.ores().blocksMoved(moves);
    }

    private void removed(Block block) {
        if (Tracking.ignored(plugin, block.getWorld())) {
            return;
        }
        Material material = block.getType();
        OreType ore = Tracking.oreOf(material);
        BlockPos pos = Tracking.pos(block);
        if (ore != null && plugin.ores().settings().censusOnMine()
                && !plugin.ores().isPlayerPlaced(pos)) {
            World world = block.getWorld();
            ChunkRef ref = new ChunkRef(world.getUID(), block.getX() >> 4, block.getZ() >> 4);
            if (!plugin.ores().isCounted(ref)) {
                startCensus(world, block.getChunk(), ref, () -> plugin.ores().placedIn(ref));
            }
        }
        // Captured now: once mined, the block itself no longer tells us what it was.
        String host = ore == null ? null : ore.hostFor(material.name());
        plugin.ores().blockRemoved(pos, ore, host);
    }
}
