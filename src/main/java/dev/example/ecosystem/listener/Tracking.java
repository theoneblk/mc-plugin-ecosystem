package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.AttributionPolicy;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fish;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tadpole;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** What every listener does with a harvest or repair: record it, credit it and alert players. */
final class Tracking {

    /** Looked up for every broken block, and for every block of a counted chunk. */
    private static final Map<Material, OreType> ORES = new EnumMap<>(Material.class);

    static {
        for (Material material : Material.values()) {
            OreType.fromBlock(material.name()).ifPresent(ore -> ORES.put(material, ore));
        }
    }

    private Tracking() {
    }

    /** The ore a block of this material is, or null. */
    static OreType oreOf(Material material) {
        return ORES.get(material);
    }

    /** Tadpoles are fish to Bukkit, but frogs to everyone else, and releasing one adds no fish. */
    static boolean isFish(Entity entity) {
        return entity instanceof Fish && !(entity instanceof Tadpole);
    }

    /** False for wind charges and the like, which list blocks they only trigger. */
    static boolean destroysBlocks(ExplosionResult result) {
        return result != ExplosionResult.KEEP && result != ExplosionResult.TRIGGER_BLOCK;
    }

    static BlockPos pos(Block b) {
        return new BlockPos(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
    }

    static boolean ignored(EcosystemPlugin plugin, World world) {
        return plugin.service().settings().isWorldIgnored(world.getName());
    }

    static boolean shouldRecord(EcosystemSettings settings, Player player) {
        return AttributionPolicy.shouldRecord(
                settings.isWorldIgnored(player.getWorld().getName()),
                settings.isGameModeIgnored(player.getGameMode().name()));
    }

    /** @param by the player responsible, or null */
    static void harvest(
            EcosystemPlugin plugin, Location where, ResourceKind kind, double units, Player by) {
        if (!plugin.service().settings().isEnabled(kind)) {
            return;
        }
        plugin.survey(where);
        RegionKey region = plugin.regionAt(where);
        if (by != null && plugin.playerSettings().contributionsEnabled()) {
            plugin.contributions().harvested(by.getUniqueId(), kind, units);
            helped(plugin, region, kind, by.getUniqueId(), -units);
        }
        plugin.notifyCrossing(plugin.service().recordHarvest(
                region, kind, units, System.currentTimeMillis()), by);
    }

    /**
     * Everyone in the region is told if it recovers. Only what was really
     * missing is credited.
     *
     * @param by the player to credit, or null
     * @return how many of {@code units} were missing
     */
    static double recover(
            EcosystemPlugin plugin, Location where, ResourceKind kind, double units, UUID by) {
        RegionKey region = plugin.regionAt(where);
        long now = System.currentTimeMillis();
        double missing = plugin.service().recoverable(region, kind, units, now);
        if (by != null && plugin.playerSettings().contributionsEnabled()) {
            plugin.contributions().restored(by, kind, missing);
            helped(plugin, region, kind, by, missing);
        }
        plugin.notifyCrossing(plugin.service().recordRecovery(region, kind, units, now), null);
        return missing;
    }

    /** Undoes {@code units} of an earlier {@link #recover}. */
    static void takeBack(
            EcosystemPlugin plugin, Location where, ResourceKind kind, double units, UUID by) {
        harvest(plugin, where, kind, units, null);
        if (by != null && plugin.playerSettings().contributionsEnabled()) {
            plugin.contributions().takenBack(by, kind, units);
            helped(plugin, plugin.regionAt(where), kind, by, -units);
        }
    }

    private static void helped(
            EcosystemPlugin plugin, RegionKey region, ResourceKind kind, UUID by, double units) {
        if (plugin.conservation().isWorkedOn(region, kind)) {
            plugin.helpers().helped(region, kind, by, units);
        }
    }

    /** The player to credit for a repair, or null if their actions are not tracked. */
    static UUID credited(EcosystemPlugin plugin, Player player) {
        if (player == null || !shouldRecord(plugin.service().settings(), player)) {
            return null;
        }
        return player.getUniqueId();
    }
}
