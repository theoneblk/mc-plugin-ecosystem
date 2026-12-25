package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.HerdPolicy;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.EcosystemService;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.entity.CreatureSpawnEvent;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * Brings small herds back to hunted regions that have recovered past the
 * strained stage, because vanilla rarely respawns animals. They do not raise
 * wildlife health: they are what the recovered health looks like. Never loads
 * chunks. Other plugins can cancel the CreatureSpawnEvent (reason CUSTOM).
 */
public final class HerdPlacer implements Runnable {

    private static final int MAX_HERDS_PER_RUN = 2;
    private static final int ATTEMPTS_PER_REGION = 10;
    /** A region with this many animals in loaded chunks needs no herd. */
    private static final int ENOUGH_ANIMALS = 8;
    private static final int PLAYER_DISTANCE = 24;

    private final EcosystemPlugin plugin;

    private final Function<Block, String> biomeKey;

    public HerdPlacer(EcosystemPlugin plugin) {
        this(plugin, block -> block.getBiome().getKey().getKey());
    }

    /** Tests supply the biome, because biomes only exist on a running server. */
    HerdPlacer(EcosystemPlugin plugin, Function<Block, String> biomeKey) {
        this.plugin = plugin;
        this.biomeKey = biomeKey;
    }

    @Override
    public void run() {
        EcosystemService service = plugin.service();
        WorldEffects effects = plugin.worldEffects();
        ResourceParams params = service.settings().params(ResourceKind.WILDLIFE);
        if (!effects.herdsEnabled() || params == null) {
            return;
        }
        long now = System.currentTimeMillis();
        int herds = 0;
        for (EcosystemService.Deficit deficit
                : Terrain.loadedDeficits(plugin, ResourceKind.WILDLIFE, now)) {
            if (herds >= MAX_HERDS_PER_RUN) {
                return;
            }
            RegionKey region = deficit.region();
            World world = plugin.regrowthWorld(region);
            // Less than one animal missing: nothing worth bringing back.
            if (world == null || deficit.amount() < 1
                    || !HerdPolicy.shouldReturn(deficit.fraction(), params.strainedBelow())
                    || plugin.dailyLimits().remaining(
                            region, ResourceKind.WILDLIFE, effects.herdsPerDay(), now) <= 0) {
                continue;
            }
            List<Chunk> chunks = Terrain.loadedChunks(
                    world, region, service.settings().regionSizeChunks());
            if (chunks.isEmpty() || countAnimals(chunks) >= ENOUGH_ANIMALS) {
                continue;
            }
            for (int i = 0; i < ATTEMPTS_PER_REGION; i++) {
                if (trySpawn(world, Terrain.randomGround(chunks))) {
                    plugin.dailyLimits().spend(region, ResourceKind.WILDLIFE, 1, now);
                    herds++;
                    break;
                }
            }
        }
    }

    private static int countAnimals(List<Chunk> chunks) {
        int count = 0;
        for (Chunk chunk : chunks) {
            for (Entity entity : chunk.getEntities()) {
                if (entity instanceof Animals) {
                    count++;
                }
            }
        }
        return count;
    }

    private boolean trySpawn(World world, Block ground) {
        List<String> species = HerdPolicy.species(biomeKey.apply(ground));
        if (species.isEmpty() || !isStandable(ground) || !Terrain.isWild(plugin, ground)) {
            return false;
        }
        Location center = ground.getLocation().add(0.5, 1, 0.5);
        if (!center.getNearbyPlayers(PLAYER_DISTANCE).isEmpty()) {
            return false; // do not appear in front of someone
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        EntityType type = EntityType.valueOf(species.get(random.nextInt(species.size())));
        int size = random.nextInt(2, 5);
        boolean any = false;
        for (int i = 0; i < size; i++) {
            int x = ground.getX() + random.nextInt(-3, 4);
            int z = ground.getZ() + random.nextInt(-3, 4);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            Block spot = Terrain.ground(world, x, z);
            if (isStandable(spot)) {
                Entity animal = world.spawnEntity(spot.getLocation().add(0.5, 1, 0.5), type,
                        CreatureSpawnEvent.SpawnReason.CUSTOM);
                any |= animal.isValid(); // false when another plugin cancelled it
            }
        }
        return any;
    }

    private static boolean isStandable(Block ground) {
        return ground.getType() == Material.GRASS_BLOCK
                && ground.getRelative(0, 1, 0).isPassable()
                && ground.getRelative(0, 2, 0).isPassable();
    }
}
