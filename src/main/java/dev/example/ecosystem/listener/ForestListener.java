package dev.example.ecosystem.listener;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ResourceKind;
import org.bukkit.ExplosionResult;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Follows real trees: natural logs that are cut, burned or blown up lower
 * forest health, and trees that grow raise it by the logs they add.
 *
 * <p>Must be registered before {@link OreListener}, which clears the
 * player-placed marker of a destroyed block at the same event priority.
 */
public final class ForestListener implements Listener {

    private final EcosystemPlugin plugin;

    public ForestListener(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (Tracking.shouldRecord(plugin.service().settings(), event.getPlayer())) {
            lost(event.getBlock(), event.getPlayer());
        }
        if (Tag.SAPLINGS.isTagged(event.getBlock().getType())) {
            forgetSapling(event.getBlock());
        }
    }

    /** A sapling popped off, e.g. because the ground under it was dug away. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDestroy(BlockDestroyEvent event) {
        if (Tag.SAPLINGS.isTagged(event.getBlock().getType())) {
            forgetSapling(event.getBlock());
        }
    }

    /** Logs are remembered so taking a building down is not logging, saplings to credit the tree. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (Tag.LOGS.isTagged(block.getType()) && !Tracking.ignored(plugin, block.getWorld())) {
            plugin.ores().trackPlaced(Tracking.pos(block));
        }
        if (Tag.SAPLINGS.isTagged(block.getType())) {
            UUID planter = plugin.playerSettings().contributionsEnabled()
                    ? Tracking.credited(plugin, event.getPlayer()) : null;
            if (planter != null) {
                plugin.contributions().saplingPlanted(Tracking.pos(block), planter);
            } else {
                forgetSapling(block);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        lost(event.getBlock(), null);
        // OreListener does not watch fire, so clear the marker here.
        plugin.ores().blockRemoved(Tracking.pos(event.getBlock()), null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        exploded(event.getExplosionResult(), event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        exploded(event.getExplosionResult(), event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent event) {
        if (Tracking.ignored(plugin, event.getLocation().getWorld())) {
            return;
        }
        int logs = 0;
        UUID world = event.getLocation().getWorld().getUID();
        // The trunk replaces every sapling of a 2x2, but a mangrove's starts above its own.
        List<BlockPos> grown = new ArrayList<>();
        grown.add(new BlockPos(world, event.getLocation().getBlockX(),
                event.getLocation().getBlockY(), event.getLocation().getBlockZ()));
        for (BlockState state : event.getBlocks()) {
            grown.add(new BlockPos(world, state.getX(), state.getY(), state.getZ()));
            if (Tag.LOGS.isTagged(state.getType())) {
                logs++;
            }
        }
        UUID planter = plugin.contributions().takeSaplings(grown);
        if (logs > 0) {
            // A wild sapling is credited to whoever used bone meal on it, if anyone did.
            Tracking.recover(plugin, event.getLocation(), ResourceKind.FOREST, logs,
                    planter != null ? planter : Tracking.credited(plugin, event.getPlayer()));
        }
    }

    private void exploded(ExplosionResult result, List<Block> blocks) {
        if (Tracking.destroysBlocks(result)) {
            for (Block block : blocks) {
                lost(block, null);
                if (Tag.SAPLINGS.isTagged(block.getType())) {
                    forgetSapling(block);
                }
            }
        }
    }

    private void lost(Block block, Player cause) {
        if (!Tag.LOGS.isTagged(block.getType()) || Tracking.ignored(plugin, block.getWorld())
                || plugin.ores().isPlayerPlaced(Tracking.pos(block))) {
            return;
        }
        Tracking.harvest(plugin, block.getLocation(), ResourceKind.FOREST, 1, cause);
    }

    /** So that whatever grows there later is not credited to whoever planted this one. */
    private void forgetSapling(Block block) {
        plugin.contributions().takeSaplings(List.of(Tracking.pos(block)));
    }
}
