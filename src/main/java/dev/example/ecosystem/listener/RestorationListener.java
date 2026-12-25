package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Bisected;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Animals;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Set;

/** Ways players repair a region. Growing trees is in {@link ForestListener}. */
public final class RestorationListener implements Listener {

    /** One bone meal makes up for this many harvested crops. */
    private static final int CROPS_PER_BONE_MEAL = 20;

    private static final Set<Material> FISH_BUCKETS = Set.of(Material.COD_BUCKET,
            Material.SALMON_BUCKET, Material.TROPICAL_FISH_BUCKET, Material.PUFFERFISH_BUCKET);

    private final EcosystemPlugin plugin;

    public RestorationListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlant(BlockPlaceEvent event) {
        if (NatureListener.kindOf(event.getBlockPlaced()) == ResourceKind.VEGETATION
                && tracked(event.getPlayer())) {
            recover(event.getBlockPlaced().getLocation(), ResourceKind.VEGETATION, 1,
                    event.getPlayer());
        }
    }

    /** Bone meal on grass: every plant that appears counts. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        if (event.getPlayer() != null && !tracked(event.getPlayer())) {
            return;
        }
        int plants = 0;
        for (BlockState state : event.getBlocks()) {
            boolean upperHalf = state.getBlockData() instanceof Bisected tall
                    && tall.getHalf() == Bisected.Half.TOP;
            if (!upperHalf && NatureListener.isPlant(state.getType())) {
                plants++;
            }
        }
        if (plants > 0) {
            recover(event.getBlock().getLocation(), ResourceKind.VEGETATION, plants,
                    event.getPlayer());
        }
    }

    /** Bone meal on bare farmland, which does nothing in vanilla, restores soil. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFertilizeSoil(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        ItemStack item = event.getItem();
        EcosystemSettings settings = plugin.service().settings();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || item == null
                || event.getHand() == null
                || block.getType() != Material.FARMLAND || item.getType() != Material.BONE_MEAL
                || !settings.isEnabled(ResourceKind.SOIL) || !tracked(event.getPlayer())) {
            return;
        }
        Player player = event.getPlayer();
        RegionKey region = plugin.regionAt(block.getLocation());
        if (plugin.service().fraction(region, ResourceKind.SOIL, System.currentTimeMillis()) > 0.995) {
            plugin.worldLink().showMessage(player, "soil_rich",
                    Component.text("The soil here is already rich.", NamedTextColor.GRAY));
            return;
        }
        event.setCancelled(true);
        player.getInventory().setItem(event.getHand(), item.subtract());
        recover(block.getLocation(), ResourceKind.SOIL, CROPS_PER_BONE_MEAL, player);
        block.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                block.getLocation().add(0.5, 1.1, 0.5), 8, 0.3, 0.1, 0.3);
        long percent = Math.round(100 * plugin.service().fraction(
                region, ResourceKind.SOIL, System.currentTimeMillis()));
        plugin.worldLink().showMessage(player, "soil_health",
                Component.text("Soil health: " + percent + "%", NamedTextColor.GREEN));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        if (event.getEntity() instanceof Animals young
                && !(young instanceof Tameable pet && pet.isTamed())
                && !Tracking.ignored(plugin, young.getLocation().getWorld())) {
            BredAnimals.born(plugin, young, Tracking.credited(
                    plugin, event.getBreeder() instanceof Player breeder ? breeder : null));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onReleaseFish(PlayerBucketEmptyEvent event) {
        if (FISH_BUCKETS.contains(event.getBucket()) && tracked(event.getPlayer())) {
            recover(event.getBlock().getLocation(), ResourceKind.FISH, 1, event.getPlayer());
        }
    }

    /** The other half of releasing: otherwise one fish could be released forever. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucketFish(PlayerBucketEntityEvent event) {
        if (Tracking.isFish(event.getEntity()) && tracked(event.getPlayer())) {
            Tracking.harvest(plugin, event.getEntity().getLocation(), ResourceKind.FISH, 1,
                    event.getPlayer());
        }
    }

    private void recover(Location where, ResourceKind kind, int units, Player by) {
        Tracking.recover(plugin, where, kind, units, Tracking.credited(plugin, by));
    }

    private boolean tracked(Player player) {
        return Tracking.shouldRecord(plugin.service().settings(), player);
    }
}
