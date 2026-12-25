package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ScarcityPolicy;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDeathEvent;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Wildlife kills and natural repopulation, plant picking, crop harvests, and
 * crop growth on worn-out soil.
 */
public final class NatureListener implements Listener {

    static final Set<Material> PLANTS = Set.of(Material.SHORT_GRASS, Material.TALL_GRASS,
            Material.FERN, Material.LARGE_FERN);

    private final EcosystemPlugin plugin;

    public NatureListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof Animals animal)
                || (animal instanceof Tameable pet && pet.isTamed())) {
            return;
        }
        Player killer = plugin.worldLink().attackers().killerOf(animal);
        if (killer != null) {
            record(killer, animal.getLocation(), ResourceKind.WILDLIFE);
        } else if (!Tracking.ignored(plugin, animal.getLocation().getWorld())) {
            BredAnimals.lost(plugin, animal);
        }
    }

    /**
     * Fewer natural spawns where wildlife is scarce, so a fast-spawning world
     * can't out-pace how quickly the simulation says it should recover.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawnAttempt(CreatureSpawnEvent event) {
        EcosystemSettings settings = plugin.service().settings();
        if (!settings.scarcityApplies(ResourceKind.WILDLIFE) || !isTrackedSpawn(event)) {
            return;
        }
        double fraction = plugin.service().fraction(plugin.regionAt(event.getLocation()),
                ResourceKind.WILDLIFE, System.currentTimeMillis());
        if (ScarcityPolicy.shouldSuppress(fraction, settings.scarcityThreshold(),
                ThreadLocalRandom.current().nextDouble())) {
            event.setCancelled(true);
        }
    }

    /** Vanilla repopulation raises wildlife health, unless any plugin cancelled the spawn. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onNaturalSpawn(CreatureSpawnEvent event) {
        if (isTrackedSpawn(event)) {
            Tracking.recover(plugin, event.getLocation(), ResourceKind.WILDLIFE, 1, null);
        }
    }

    private boolean isTrackedSpawn(CreatureSpawnEvent event) {
        return event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL
                && event.getEntity() instanceof Animals
                && !Tracking.ignored(plugin, event.getLocation().getWorld());
    }

    /**
     * Poor soil slows every growth stage of a crop. Ripening does not restore
     * soil: each harvest needs one, so the two would always cancel out.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCropGrow(BlockGrowEvent event) {
        EcosystemSettings settings = plugin.service().settings();
        if (!settings.scarcityApplies(ResourceKind.SOIL)
                || !Tag.CROPS.isTagged(event.getBlock().getType())) {
            return;
        }
        Location where = event.getBlock().getLocation();
        if (settings.isWorldIgnored(where.getWorld().getName())) {
            return;
        }
        double fraction = plugin.service().fraction(
                plugin.regionAt(where), ResourceKind.SOIL, System.currentTimeMillis());
        if (ScarcityPolicy.shouldSuppress(fraction, settings.scarcityThreshold(),
                ThreadLocalRandom.current().nextDouble())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        ResourceKind kind = kindOf(event.getBlock());
        if (kind != null) {
            record(event.getPlayer(), event.getBlock().getLocation(), kind);
        }
    }

    /** Crops washed away by water wear soil out like picking them does. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (event.getBlock().getType() != Material.DRAGON_EGG) {
            harvestedByNobody(event.getToBlock());
        }
    }

    /** Villagers harvesting. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityHarvest(EntityChangeBlockEvent event) {
        if (event.getTo() == Material.AIR) {
            harvestedByNobody(event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        event.getBlocks().forEach(this::harvestedByNobody);
    }

    private void harvestedByNobody(Block block) {
        EcosystemSettings settings = plugin.service().settings();
        Location where = block.getLocation();
        if (kindOf(block) == ResourceKind.SOIL
                && !settings.isWorldIgnored(where.getWorld().getName())) {
            Tracking.harvest(plugin, where, ResourceKind.SOIL, 1, null);
        }
    }

    /** VEGETATION for wild plants, SOIL for a ripe crop, otherwise null. */
    static ResourceKind kindOf(Block block) {
        Material type = block.getType();
        if (isPlant(type)) {
            return ResourceKind.VEGETATION;
        }
        if (Tag.CROPS.isTagged(type) && block.getBlockData() instanceof Ageable crop
                && crop.getAge() == crop.getMaximumAge()) {
            return ResourceKind.SOIL;
        }
        return null;
    }

    static boolean isPlant(Material type) {
        return PLANTS.contains(type) || Tag.FLOWERS.isTagged(type);
    }

    private void record(Player player, Location where, ResourceKind kind) {
        if (Tracking.shouldRecord(plugin.service().settings(), player)) {
            Tracking.harvest(plugin, where, kind, 1, player);
        }
    }
}
