package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.service.EcosystemService;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Replants bare, hydrated farmland in regions with worn-out soil. That includes
 * players' farms, so it can be switched off.
 *
 * <p>Copies a crop growing nearby, or picks a random one from {@link #CROPS}
 * if there is none. Only finds farmland exposed to the sky by the world's
 * height map. Never loads chunks, and skips ignored worlds.
 */
public final class CropPlacer implements Runnable {

    /** Crops that grow directly on farmland with simple age-based growth. */
    private static final List<Material> CROPS = List.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS);

    /** Caps how many plants one run places, regardless of total deficit. */
    private static final int MAX_PLANTS_PER_RUN = 20;
    /** One plant is "owed" per this many units of soil deficit. */
    private static final double UNITS_PER_PLANT = 10.0;
    private static final int ATTEMPTS_PER_REGION = 40;
    /** Vanilla hydrates farmland from water within this many blocks, same level. */
    private static final int HYDRATION_RADIUS = 4;

    private final EcosystemPlugin plugin;

    public CropPlacer(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        EcosystemService service = plugin.service();
        if (!plugin.worldEffects().cropsEnabled()
                || !service.settings().isEnabled(ResourceKind.SOIL)) {
            return;
        }
        long now = System.currentTimeMillis();
        int sizeChunks = service.settings().regionSizeChunks();
        int planted = 0;
        for (EcosystemService.Deficit deficit
                : Terrain.loadedDeficits(plugin, ResourceKind.SOIL, now)) {
            if (planted >= MAX_PLANTS_PER_RUN) {
                break;
            }
            RegionKey region = deficit.region();
            World world = plugin.regrowthWorld(region);
            if (world == null) {
                continue;
            }
            int owed = Math.min(MAX_PLANTS_PER_RUN - planted,
                    (int) (deficit.amount() / UNITS_PER_PLANT));
            planted += plantInRegion(world, region, sizeChunks, owed);
        }
    }

    private int plantInRegion(World world, RegionKey region, int sizeChunks, int owed) {
        if (owed <= 0) {
            return 0;
        }
        int minX = RegionGrid.minBlock(region.rx(), sizeChunks);
        int minZ = RegionGrid.minBlock(region.rz(), sizeChunks);
        int span = sizeChunks * 16;
        int planted = 0;
        for (int attempt = 0; attempt < ATTEMPTS_PER_REGION && planted < owed; attempt++) {
            int x = minX + ThreadLocalRandom.current().nextInt(span);
            int z = minZ + ThreadLocalRandom.current().nextInt(span);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            if (tryPlant(world, x, z)) {
                planted++;
            }
        }
        return planted;
    }

    private boolean tryPlant(World world, int x, int z) {
        Block top = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (top.getType() != Material.FARMLAND
                || !Terrain.isLoadedAround(top, HYDRATION_RADIUS) || !isHydrated(top)) {
            return false;
        }
        Block above = top.getRelative(0, 1, 0);
        if (above.getType() != Material.AIR) {
            return false;
        }
        CropRegenerateEvent event = new CropRegenerateEvent(above);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        above.setType(cropFor(above));
        return true;
    }

    private static Material cropFor(Block spot) {
        for (int radius = 1; radius <= HYDRATION_RADIUS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Material type = spot.getRelative(dx, 0, dz).getType();
                    if (CROPS.contains(type)) {
                        return type;
                    }
                }
            }
        }
        return CROPS.get(ThreadLocalRandom.current().nextInt(CROPS.size()));
    }

    private boolean isHydrated(Block farmland) {
        for (int dx = -HYDRATION_RADIUS; dx <= HYDRATION_RADIUS; dx++) {
            for (int dz = -HYDRATION_RADIUS; dz <= HYDRATION_RADIUS; dz++) {
                if (farmland.getRelative(dx, 0, dz).getType() == Material.WATER) {
                    return true;
                }
            }
        }
        return false;
    }
}
