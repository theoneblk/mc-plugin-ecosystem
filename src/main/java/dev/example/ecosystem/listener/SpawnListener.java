package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.SpawnChangeEvent;
import org.bukkit.event.world.WorldLoadEvent;

/** Keeps the reserves around spawn right when worlds load late or spawns move. */
public final class SpawnListener implements Listener {

    private final EcosystemPlugin plugin;

    public SpawnListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldLoad(WorldLoadEvent event) {
        plugin.updateSpawnReserves();
        plugin.conservationChanged();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawnChange(SpawnChangeEvent event) {
        plugin.updateSpawnReserves();
        plugin.conservationChanged();
    }
}
