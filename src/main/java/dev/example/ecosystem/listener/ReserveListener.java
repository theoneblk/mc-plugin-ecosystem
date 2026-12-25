package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.worldcore.api.Notice;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerFishEvent;

/** Blocks harvesting inside protected reserves. */
public final class ReserveListener implements Listener {

    private final EcosystemPlugin plugin;

    public ReserveListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        // Taking down what a player built is not harvesting.
        boolean natural = (Tag.LOGS.isTagged(block.getType())
                || Tracking.oreOf(block.getType()) != null)
                && !plugin.ores().isPlayerPlaced(Tracking.pos(block));
        if (natural || NatureListener.kindOf(block) != null) {
            guard(event, event.getPlayer(), block.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Animals animal)
                || (animal instanceof Tameable pet && pet.isTamed())) {
            return;
        }
        if (plugin.worldLink().attackers().responsible(event) instanceof Player player) {
            guard(event, player, animal.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            guard(event, event.getPlayer(), event.getHook().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFish(PlayerBucketEntityEvent event) {
        if (Tracking.isFish(event.getEntity())) {
            guard(event, event.getPlayer(), event.getEntity().getLocation());
        }
    }

    private void guard(Cancellable event, Player player, Location where) {
        if (plugin.conservation().isReserve(plugin.regionAt(where))
                && !player.hasPermission("ecosystem.reserve.bypass")) {
            event.setCancelled(true);
            plugin.worldLink().publish(Notice.answer(player)
                    .chat(Component.text("This is a protected reserve.", NamedTextColor.GRAY)));
        }
    }
}
