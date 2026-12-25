package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ScarcityPolicy;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.worldcore.api.Notice;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Tag;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;

import java.util.concurrent.ThreadLocalRandom;

/** Thin adapter: gathers inputs from fishing events and defers to domain logic. */
public final class FishingListener implements Listener {

    private final EcosystemPlugin plugin;

    public FishingListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Depleted water loses some catches; healthy water sometimes gives an
     * extra fish. Runs before the catch is recorded, so a lost catch never
     * counts and an extra fish does.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCatchAttempt(PlayerFishEvent event) {
        EcosystemSettings settings = plugin.service().settings();
        if (!settings.isEnabled(ResourceKind.FISH)) {
            return;
        }
        if (!isFishCatch(event) || !Tracking.shouldRecord(settings, event.getPlayer())) {
            return;
        }
        RegionKey key = plugin.regionAt(event.getHook().getLocation());
        double fraction = plugin.service()
                .fraction(key, ResourceKind.FISH, System.currentTimeMillis());
        WorldEffects effects = plugin.worldEffects();
        if (settings.scarcityApplies(ResourceKind.FISH) && ScarcityPolicy.shouldSuppress(
                fraction, settings.scarcityThreshold(),
                ThreadLocalRandom.current().nextDouble())) {
            event.setCancelled(true);
            plugin.worldLink().publish(Notice.answer(event.getPlayer())
                    .chat(Component.text(settings.scarcityMessage(), NamedTextColor.GRAY)));
        } else if (fraction >= effects.fishBonusAbove()
                && ThreadLocalRandom.current().nextDouble() < effects.fishBonusChance()) {
            Item caught = (Item) event.getCaught();
            caught.setItemStack(caught.getItemStack().add());
        }
    }

    /** Records only catches that actually happened (not cancelled by anyone). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCatch(PlayerFishEvent event) {
        EcosystemSettings settings = plugin.service().settings();
        if (!settings.isEnabled(ResourceKind.FISH)
                || !isFishCatch(event)
                || !Tracking.shouldRecord(settings, event.getPlayer())) {
            return;
        }
        int fish = ((Item) event.getCaught()).getItemStack().getAmount();
        Tracking.harvest(plugin, event.getHook().getLocation(), ResourceKind.FISH, fish,
                event.getPlayer());
    }

    /** Junk and treasure are not fish; only items tagged as fish count. */
    private static boolean isFishCatch(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return false;
        }
        Entity caught = event.getCaught();
        return caught instanceof Item item
                && Tag.ITEMS_FISHES.isTagged(item.getItemStack().getType());
    }
}
