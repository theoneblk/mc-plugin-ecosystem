package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.TreePolicy;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.EcosystemService;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Plants saplings in regions that lost trees. Planting does not raise forest
 * health; the trees do, once they grow (see
 * {@link dev.example.ecosystem.listener.ForestListener}).
 *
 * <p>Bounded three ways: a daily limit per region, a minimum spacing, and a
 * distance to anything built. Never loads chunks.
 */
public final class ForestPlacer implements Runnable {

    private static final int MAX_TREES_PER_RUN = 10;
    private static final int MAX_ATTEMPTS_PER_RUN = 120;
    private static final int ATTEMPTS_PER_REGION = 20;
    /** One tree is owed per this many missing logs. */
    private static final double UNITS_PER_TREE = 10.0;
    private static final int MIN_SKY_LIGHT = 9;

    private final EcosystemPlugin plugin;

    private final Function<Block, String> biomeKey;

    public ForestPlacer(EcosystemPlugin plugin) {
        this(plugin, block -> block.getBiome().getKey().getKey());
    }

    /** Tests supply the biome, because biomes only exist on a running server. */
    ForestPlacer(EcosystemPlugin plugin, Function<Block, String> biomeKey) {
        this.plugin = plugin;
        this.biomeKey = biomeKey;
    }

    @Override
    public void run() {
        EcosystemService service = plugin.service();
        WorldEffects effects = plugin.worldEffects();
        if (!effects.treesEnabled() || !service.settings().isEnabled(ResourceKind.FOREST)) {
            return;
        }
        long now = System.currentTimeMillis();
        int trees = MAX_TREES_PER_RUN;
        int attempts = MAX_ATTEMPTS_PER_RUN;
        for (EcosystemService.Deficit deficit
                : Terrain.loadedDeficits(plugin, ResourceKind.FOREST, now)) {
            if (trees <= 0 || attempts <= 0) {
                return;
            }
            RegionKey region = deficit.region();
            int owed = Math.min(trees, Math.min((int) (deficit.amount() / UNITS_PER_TREE),
                    plugin.dailyLimits().remaining(
                            region, ResourceKind.FOREST, effects.treesPerDay(), now)));
            World world = plugin.regrowthWorld(region);
            if (owed <= 0 || world == null) {
                continue;
            }
            List<Chunk> chunks = Terrain.loadedChunks(
                    world, region, service.settings().regionSizeChunks());
            if (chunks.isEmpty()) {
                continue;
            }
            int planted = 0;
            for (int i = 0; i < ATTEMPTS_PER_REGION && planted < owed && attempts > 0; i++) {
                attempts--;
                if (tryPlant(Terrain.randomGround(chunks), effects.treeSpacing())) {
                    planted++;
                }
            }
            if (planted > 0) {
                plugin.dailyLimits().spend(region, ResourceKind.FOREST, planted, now);
                trees -= planted;
            }
        }
    }

    private boolean tryPlant(Block ground, int spacing) {
        TreePolicy.Tree tree =
                TreePolicy.forBiome(biomeKey.apply(ground)).orElse(null);
        if (tree == null || !Terrain.isLoadedAround(ground, spacing + 1)) {
            return false;
        }
        List<Block> spots = new ArrayList<>();
        for (int dx = 0; dx < tree.width(); dx++) {
            for (int dz = 0; dz < tree.width(); dz++) {
                Block base = ground.getRelative(dx, 0, dz);
                Block spot = base.getRelative(0, 1, 0);
                if (!canRoot(base.getType()) || !isOpen(spot.getType())
                        || spot.getLightFromSky() < MIN_SKY_LIGHT) {
                    return false;
                }
                spots.add(spot);
            }
        }
        if (isCrowded(ground, spacing) || !Terrain.isWild(plugin, ground)) {
            return false;
        }
        // Ask about every block first, so a 2x2 is planted whole or not at all.
        for (Block spot : spots) {
            ForestRegenerateEvent event = new ForestRegenerateEvent(spot);
            plugin.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return false;
            }
        }
        Material sapling = Material.valueOf(tree.sapling());
        spots.forEach(spot -> spot.setType(sapling));
        return true;
    }

    private static boolean canRoot(Material type) {
        return type == Material.GRASS_BLOCK || type == Material.DIRT
                || type == Material.PODZOL || type == Material.COARSE_DIRT
                || type == Material.MUD;
    }

    private static boolean isOpen(Material type) {
        return type == Material.AIR || type == Material.SHORT_GRASS
                || type == Material.FERN || type == Material.SNOW;
    }

    private static boolean isCrowded(Block ground, int spacing) {
        for (int dx = -spacing; dx <= spacing + 1; dx++) {
            for (int dz = -spacing; dz <= spacing + 1; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    Material type = ground.getRelative(dx, dy, dz).getType();
                    if (Tag.SAPLINGS.isTagged(type) || Tag.LOGS.isTagged(type)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
