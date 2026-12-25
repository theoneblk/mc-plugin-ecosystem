package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.service.EcosystemService;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Finds natural ground that is safe to change. Never loads chunks. */
final class Terrain {

    /** Natural terrain besides logs, leaves, saplings and flowers. Anything else counts as built. */
    private static final Set<Material> NATURAL = EnumSet.of(
            Material.AIR, Material.CAVE_AIR, Material.WATER, Material.LAVA,
            Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL,
            Material.ROOTED_DIRT, Material.MYCELIUM, Material.MUD, Material.MUDDY_MANGROVE_ROOTS,
            Material.MANGROVE_ROOTS, Material.CLAY, Material.GRAVEL, Material.SAND,
            Material.RED_SAND, Material.SANDSTONE, Material.STONE, Material.ANDESITE,
            Material.DIORITE, Material.GRANITE, Material.DEEPSLATE, Material.TUFF,
            Material.CALCITE, Material.COAL_ORE, Material.COPPER_ORE, Material.IRON_ORE,
            Material.EMERALD_ORE, Material.SNOW, Material.SNOW_BLOCK, Material.POWDER_SNOW,
            Material.ICE, Material.PACKED_ICE, Material.SHORT_GRASS, Material.TALL_GRASS,
            Material.FERN, Material.LARGE_FERN, Material.DEAD_BUSH, Material.BUSH,
            Material.FIREFLY_BUSH, Material.LEAF_LITTER, Material.WILDFLOWERS,
            Material.SHORT_DRY_GRASS, Material.TALL_DRY_GRASS, Material.VINE, Material.LILY_PAD,
            Material.SUGAR_CANE, Material.SEAGRASS, Material.TALL_SEAGRASS, Material.KELP,
            Material.KELP_PLANT, Material.SWEET_BERRY_BUSH, Material.BAMBOO, Material.COCOA,
            Material.BROWN_MUSHROOM, Material.RED_MUSHROOM, Material.MUSHROOM_STEM,
            Material.BROWN_MUSHROOM_BLOCK, Material.RED_MUSHROOM_BLOCK, Material.BEE_NEST,
            Material.MOSS_BLOCK, Material.MOSS_CARPET, Material.PALE_MOSS_BLOCK,
            Material.PALE_MOSS_CARPET, Material.PALE_HANGING_MOSS, Material.PINK_PETALS);

    private Terrain() {
    }

    /** Every region of a tracked world with at least one loaded chunk. */
    static Set<RegionKey> loadedRegions(EcosystemPlugin plugin) {
        EcosystemSettings settings = plugin.service().settings();
        Set<RegionKey> out = new HashSet<>();
        for (World world : plugin.getServer().getWorlds()) {
            if (settings.isWorldIgnored(world.getName())) {
                continue;
            }
            for (Chunk chunk : world.getLoadedChunks()) {
                out.add(new ChunkRef(world.getUID(), chunk.getX(), chunk.getZ())
                        .region(settings.regionSizeChunks()));
            }
        }
        return out;
    }

    /**
     * Loaded regions short of {@code kind}, shuffled so that none of them can
     * use up every run's limits.
     */
    static List<EcosystemService.Deficit> loadedDeficits(
            EcosystemPlugin plugin, ResourceKind kind, long now) {
        List<EcosystemService.Deficit> out =
                plugin.service().deficits(kind, now, loadedRegions(plugin)::contains);
        Collections.shuffle(out);
        return out;
    }

    static List<Chunk> loadedChunks(World world, RegionKey region, int sizeChunks) {
        List<Chunk> out = new ArrayList<>();
        int baseX = RegionGrid.minBlock(region.rx(), sizeChunks) >> 4;
        int baseZ = RegionGrid.minBlock(region.rz(), sizeChunks) >> 4;
        for (int cx = baseX; cx < baseX + sizeChunks; cx++) {
            for (int cz = baseZ; cz < baseZ + sizeChunks; cz++) {
                if (world.isChunkLoaded(cx, cz)) {
                    out.add(world.getChunkAt(cx, cz));
                }
            }
        }
        return out;
    }

    /** The ground at a random column of one of {@code chunks} (which must not be empty). */
    static Block randomGround(List<Chunk> chunks) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Chunk chunk = chunks.get(random.nextInt(chunks.size()));
        return ground(chunk.getWorld(), (chunk.getX() << 4) + random.nextInt(16),
                (chunk.getZ() << 4) + random.nextInt(16));
    }

    /** Top solid block under any trees and snow cover. The chunk must be loaded. */
    static Block ground(World world, int x, int z) {
        Block top = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        return top.getType() == Material.SNOW ? top.getRelative(0, -1, 0) : top;
    }

    /** Whether every chunk within {@code radius} blocks of a block is loaded. */
    static boolean isLoadedAround(Block center, int radius) {
        World world = center.getWorld();
        for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; cx++) {
            for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** No sign of building within the configured distance. False if that cannot be told. */
    static boolean isWild(EcosystemPlugin plugin, Block ground) {
        int radius = plugin.worldEffects().buildDistance();
        if (!isLoadedAround(ground, radius)) {
            return false;
        }
        for (int dy = -1; dy <= 4; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (isBuilt(plugin, ground.getRelative(dx, dy, dz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean isBuilt(EcosystemPlugin plugin, Block block) {
        Material type = block.getType();
        if (Tag.LOGS.isTagged(type) || type == Material.STONE) {
            return plugin.ores().isPlayerPlaced(pos(block));
        }
        return !NATURAL.contains(type) && !Tag.LEAVES.isTagged(type)
                && !Tag.SAPLINGS.isTagged(type) && !Tag.FLOWERS.isTagged(type);
    }

    static BlockPos pos(Block b) {
        return new BlockPos(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
    }
}
