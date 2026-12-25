package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.GroundPolicy;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.service.GroundService;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Shows plant health on the ground: grass turns to coarse dirt where plants
 * are strained, and exactly those blocks turn back as they recover. Regions
 * past the strained stage also regrow short grass. Never loads chunks.
 */
public final class GroundCoverPlacer implements Runnable {

    private static final int MAX_CHANGES_PER_RUN = 20;
    private static final int MAX_CHANGES_PER_REGION = 8;
    private static final int MAX_ATTEMPTS_PER_RUN = 120;
    private static final int ATTEMPTS_PER_REGION = 20;
    private static final int GRASS_PER_DAY = 100;
    /** Short grass is owed per this many missing plants. */
    private static final double UNITS_PER_GRASS = 10.0;

    private final EcosystemPlugin plugin;

    public GroundCoverPlacer(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        long now = System.currentTimeMillis();
        int changes = restore(now);
        EcosystemService service = plugin.service();
        WorldEffects effects = plugin.worldEffects();
        ResourceParams params = service.settings().params(ResourceKind.VEGETATION);
        if (!effects.groundEnabled() || params == null) {
            return;
        }
        int attempts = MAX_ATTEMPTS_PER_RUN;
        for (EcosystemService.Deficit deficit
                : Terrain.loadedDeficits(plugin, ResourceKind.VEGETATION, now)) {
            if (changes >= MAX_CHANGES_PER_RUN || attempts <= 0) {
                return;
            }
            RegionKey region = deficit.region();
            boolean strained = deficit.fraction() < params.strainedBelow();
            int owed = strained
                    ? wanted(deficit.fraction(), params, effects) - plugin.ground().count(region)
                    : Math.min((int) (deficit.amount() / UNITS_PER_GRASS),
                            plugin.dailyLimits().remaining(
                                    region, ResourceKind.VEGETATION, GRASS_PER_DAY, now));
            World world = plugin.regrowthWorld(region);
            if (owed <= 0 || world == null) {
                continue;
            }
            List<Chunk> chunks = Terrain.loadedChunks(
                    world, region, service.settings().regionSizeChunks());
            if (chunks.isEmpty()) {
                continue;
            }
            int limit = Math.min(owed, Math.min(MAX_CHANGES_PER_REGION, MAX_CHANGES_PER_RUN - changes));
            int done = 0;
            for (int i = 0; i < ATTEMPTS_PER_REGION && done < limit && attempts > 0; i++) {
                attempts--;
                Block ground = Terrain.randomGround(chunks);
                if (strained ? tryWear(ground) : tryGrow(ground)) {
                    done++;
                }
            }
            if (!strained && done > 0) {
                plugin.dailyLimits().spend(region, ResourceKind.VEGETATION, done, now);
            }
            changes += done;
        }
    }

    private static int wanted(double fraction, ResourceParams params, WorldEffects effects) {
        return GroundPolicy.barePatches(
                fraction, params.strainedBelow(), effects.maxBarePatches());
    }

    /** Turns surplus patches back into grass, also after the feature is switched off. */
    private int restore(long now) {
        GroundService ground = plugin.ground();
        EcosystemService service = plugin.service();
        WorldEffects effects = plugin.worldEffects();
        ResourceParams params = service.settings().params(ResourceKind.VEGETATION);
        int changes = 0;
        List<RegionKey> regions = new ArrayList<>(ground.regions());
        Collections.shuffle(regions);
        for (RegionKey region : regions) {
            World world = plugin.getServer().getWorld(region.world());
            if (world == null) {
                continue;
            }
            int wanted = !effects.groundEnabled() || params == null ? 0
                    : wanted(service.fraction(region, ResourceKind.VEGETATION, now), params, effects);
            int surplus = Math.min(MAX_CHANGES_PER_REGION, ground.count(region) - wanted);
            if (surplus <= 0) {
                continue;
            }
            for (BlockPos pos : ground.in(region)) {
                if (surplus <= 0 || changes >= MAX_CHANGES_PER_RUN) {
                    break;
                }
                if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                    continue;
                }
                Block block = world.getBlockAt(pos.x(), pos.y(), pos.z());
                // A block someone changed or built on since is theirs now; just forget it.
                if (block.getType() == Material.COARSE_DIRT
                        && !block.getRelative(0, 1, 0).isSolid()) {
                    if (!allowed(block, Material.GRASS_BLOCK)) {
                        continue;
                    }
                    block.setType(Material.GRASS_BLOCK);
                }
                ground.remove(pos);
                surplus--;
                changes++;
            }
        }
        return changes;
    }

    private boolean tryWear(Block ground) {
        if (ground.getType() != Material.GRASS_BLOCK
                || !ground.getRelative(0, 1, 0).isEmpty()
                || !Terrain.isWild(plugin, ground)
                || !allowed(ground, Material.COARSE_DIRT)) {
            return false;
        }
        ground.setType(Material.COARSE_DIRT);
        plugin.ground().add(Terrain.pos(ground));
        return true;
    }

    private boolean tryGrow(Block ground) {
        Block above = ground.getRelative(0, 1, 0);
        if (ground.getType() != Material.GRASS_BLOCK || !above.isEmpty()
                || !Terrain.isWild(plugin, ground)
                || !allowed(above, Material.SHORT_GRASS)) {
            return false;
        }
        above.setType(Material.SHORT_GRASS);
        return true;
    }

    private boolean allowed(Block block, Material to) {
        GroundCoverChangeEvent event = new GroundCoverChangeEvent(block, to);
        plugin.getServer().getPluginManager().callEvent(event);
        return !event.isCancelled();
    }
}
