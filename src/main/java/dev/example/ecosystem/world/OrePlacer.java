package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.service.OreService;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Places due ore, a few blocks per run, into buried natural rock in loaded
 * chunks. Never loads a chunk.
 */
public final class OrePlacer implements Runnable {

    private static final int ATTEMPTS_PER_RUN = 400;
    private static final int MIN_VEIN_SIZE = 2;
    private static final int MAX_VEIN_SIZE = 6;
    private static final BlockFace[] FACES = {
        BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
        BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    /** A block's coordinates, local to the vein-growth search (one chunk, one world). */
    private record Coord(int x, int y, int z) {
    }

    private final EcosystemPlugin plugin;
    private int cursor;

    public OrePlacer(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        OreService ores = plugin.ores();
        long now = System.currentTimeMillis();
        List<OreService.Due> due = ores.due(now);
        if (due.isEmpty()) {
            return;
        }
        // Ore stays due until somebody visits, so most of it is in unloaded regions.
        Set<RegionKey> loaded = Terrain.loadedRegions(plugin);
        due.removeIf(next -> !loaded.contains(next.region()));
        int blocks = ores.settings().maxBlocksPerRun();
        int attempts = ATTEMPTS_PER_RUN;
        OreSettings.Placement placement = ores.settings().placement();
        for (int i = 0; i < due.size() && blocks > 0 && attempts > 0; i++) {
            OreService.Due next = due.get(Math.floorMod(cursor++, due.size()));
            World world = plugin.regrowthWorld(next.region());
            if (world == null) {
                continue;
            }
            int target = Math.min(blocks, next.blocks());
            int placed = 0;

            if (placement != OreSettings.Placement.RANDOM) {
                int[] result = placeFromMinedSpots(world, next, target, attempts);
                placed += result[0];
                attempts -= result[1];
            }
            if (placement != OreSettings.Placement.EXACT && placed < target && attempts > 0) {
                int[] result = placeRandomly(world, next, target - placed, attempts);
                placed += result[0];
                attempts -= result[1];
            }

            blocks -= placed;
            ores.regenerated(next, placed, now);
        }
    }

    /** @return {placed, attemptsSpent} */
    private int[] placeFromMinedSpots(World world, OreService.Due next, int target, int attempts) {
        OreService ores = plugin.ores();
        int placed = 0;
        int spent = 0;
        Set<BlockPos> unusable = new HashSet<>();
        OreService.MinedSpot spot;
        while (placed < target && spent < attempts
                && (spot = ores.peekMinedSpot(next.region(), next.ore())) != null) {
            BlockPos pos = spot.pos();
            if (unusable.contains(pos)) {
                break; // been through all spots; only unusable ones are left
            }
            if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                // Never load a chunk; try again once it's loaded.
                unusable.add(pos);
                ores.postponeMinedSpot(next.region(), next.ore(), pos);
                continue;
            }
            spent++;
            Block block = world.getBlockAt(pos.x(), pos.y(), pos.z());
            if (isOccupied(block)) {
                unusable.add(pos);
                ores.postponeMinedSpot(next.region(), next.ore(), pos);
                continue;
            }
            ores.takeMinedSpot(next.region(), next.ore(), pos);
            if (tryPlaceExact(block, next.ore(), spot.host())) {
                placed++;
            }
            // Consumed either way: a spot that failed (built over, cancelled) won't ever
            // become placeable again on its own.
        }
        return new int[] {placed, spent};
    }

    /** @return {placed, attemptsSpent} */
    private int[] placeRandomly(World world, OreService.Due next, int target, int attempts) {
        OreService ores = plugin.ores();
        List<ChunkRef> loaded = new ArrayList<>();
        for (ChunkRef chunk : ores.countedChunks(next.region())) {
            if (world.isChunkLoaded(chunk.cx(), chunk.cz())) {
                loaded.add(chunk);
            }
        }
        if (loaded.isEmpty()) {
            return new int[] {0, 0};
        }
        Collections.shuffle(loaded);
        // Share the attempt budget so one impossible ore cannot use it all.
        int share = Math.min(attempts, 100);
        // A vein is never bigger than what's actually owed overall (next.blocks(), the
        // region's real depletion), only ever capped further by MAX_VEIN_SIZE so one huge
        // deficit doesn't regenerate as a single unnaturally large blob.
        int veinCeiling = Math.max(MIN_VEIN_SIZE, Math.min(MAX_VEIN_SIZE, next.blocks()));
        int placed = 0;
        int spent = 0;
        int index = 0;
        while (placed < target && spent < share) {
            ChunkRef chunk = loaded.get(index++ % loaded.size());
            int veinGoal = Math.min(target - placed,
                    ThreadLocalRandom.current().nextInt(MIN_VEIN_SIZE, veinCeiling + 1));
            int[] vein = placeVein(world, chunk, next.ore(), veinGoal, share - spent);
            if (vein[1] == 0) {
                // No progress is possible (the ore's Y range is outside this world).
                // Stop rather than spin forever on the main thread.
                break;
            }
            placed += vein[0];
            spent += vein[1];
        }
        return new int[] {placed, spent};
    }

    /**
     * Grows a small blob of ore from one random seed, like a vein, instead of
     * placing isolated single blocks. Stays within {@code chunk} and the
     * ore's Y range. @return {placed, attemptsSpent}
     */
    private int[] placeVein(World world, ChunkRef chunk, OreType ore, int veinGoal, int attemptBudget) {
        OreSettings.Limit limit = plugin.ores().settings().limits().get(ore);
        int low = Math.max(limit.minY(), world.getMinHeight() + 1);
        int high = Math.min(limit.maxY(), world.getMaxHeight() - 2);
        if (low > high || attemptBudget <= 0) {
            return new int[] {0, 0};
        }
        int baseX = (chunk.cx() << 4) + 1;
        int baseZ = (chunk.cz() << 4) + 1;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        // 1..14 keeps every neighbour inside this chunk.
        Block seed = world.getBlockAt(baseX + random.nextInt(14), random.nextInt(low, high + 1),
                baseZ + random.nextInt(14));
        if (!tryPlaceAt(seed, ore)) {
            return new int[] {0, 1};
        }
        int placed = 1;
        int spent = 1;
        Set<Coord> visited = new HashSet<>();
        visited.add(new Coord(seed.getX(), seed.getY(), seed.getZ()));
        List<Block> frontier = new ArrayList<>();
        addUnvisitedNeighbours(frontier, visited, seed, baseX, baseZ, low, high);
        while (placed < veinGoal && spent < attemptBudget && !frontier.isEmpty()) {
            Block candidate = frontier.remove(random.nextInt(frontier.size()));
            spent++;
            if (tryPlaceAt(candidate, ore)) {
                placed++;
                addUnvisitedNeighbours(frontier, visited, candidate, baseX, baseZ, low, high);
            }
        }
        return new int[] {placed, spent};
    }

    private void addUnvisitedNeighbours(List<Block> frontier, Set<Coord> visited, Block from,
            int baseX, int baseZ, int low, int high) {
        for (BlockFace face : FACES) {
            Block neighbour = from.getRelative(face);
            int x = neighbour.getX();
            int y = neighbour.getY();
            int z = neighbour.getZ();
            if (x < baseX || x >= baseX + 14 || z < baseZ || z >= baseZ + 14
                    || y < low || y > high) {
                continue; // stay inside this chunk and the ore's Y range
            }
            if (visited.add(new Coord(x, y, z))) {
                frontier.add(neighbour);
            }
        }
    }

    private boolean tryPlaceAt(Block block, OreType ore) {
        for (BlockFace face : FACES) {
            if (!block.getRelative(face).getType().isOccluding()) {
                return false; // exposed to air, water or similar
            }
        }
        // Random placement replaces natural host rock still standing, so the ore variant
        // (stone vs. deepslate) comes from what's actually there right now.
        return place(block, ore.blockFor(block.getType().name()));
    }

    /**
     * A spot ore was mined from, so the host rock recorded at mining time (not the live
     * block, which is empty now) decides the ore variant. Only fills it if it's still an
     * untouched hole - never overwrites whatever a player may have built there since.
     */
    private boolean tryPlaceExact(Block block, OreType ore, String host) {
        if (!block.isEmpty()) {
            return false;
        }
        return place(block, ore.blockFor(host));
    }

    /** Whether a player or other creature is in the way and would be stuck in the ore. */
    private static boolean isOccupied(Block block) {
        return !block.getWorld().getNearbyEntities(
                new BoundingBox(block.getX(), block.getY(), block.getZ(),
                        block.getX() + 1, block.getY() + 1, block.getZ() + 1),
                entity -> entity instanceof LivingEntity).isEmpty();
    }

    private boolean place(Block block, Optional<String> material) {
        if (material.isEmpty() || plugin.ores().isPlayerPlaced(Terrain.pos(block))) {
            return false;
        }
        OreRegenerateEvent event = new OreRegenerateEvent(block);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        block.setType(Material.valueOf(material.get()), false);
        return true;
    }
}
