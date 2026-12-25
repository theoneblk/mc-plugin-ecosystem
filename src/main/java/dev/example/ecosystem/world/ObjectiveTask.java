package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.ObjectiveRewards;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.ResourceText;
import dev.example.ecosystem.service.ConservationService;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.worldcore.api.Notice;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.CommandException;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Checks conservation objectives. Regions meeting all of those set by an admin
 * recover faster. When one is reached, the players who helped are rewarded,
 * as soon as they are online; or, if configured, whoever is there, in which
 * case the payout waits until somebody is. Also starts automatic objectives.
 */
public final class ObjectiveTask implements Runnable {

    private final EcosystemPlugin plugin;
    private int nextKind;

    public ObjectiveTask(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        ObjectiveRewards rewards = plugin.objectiveRewards();
        long now = System.currentTimeMillis();
        if (rewards.enabled() && rewards.automatic()) {
            startAutomatic(rewards, now);
        }
        Set<RegionKey> thriving = new HashSet<>();
        for (RegionKey region : plugin.conservation().regionsWithObjectives()) {
            World world = plugin.trackedWorld(region);
            if (world != null && check(region, world, rewards, now)) {
                thriving.add(region);
            }
        }
        plugin.service().setThriving(thriving, rewards.enabled() ? rewards.recoveryBonus() : 1.0);
        if (rewards.enabled()) {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                plugin.helpers().takeOwed(player.getUniqueId()).forEach((kind, count) -> {
                    plugin.worldLink().publish(Notice.news(List.of(player)).chat(Component.text(
                            "Thank you for helping to restore the " + kind.id() + " of a region!",
                            NamedTextColor.GREEN)));
                    for (int i = 0; i < count; i++) {
                        reward(player, rewards);
                    }
                });
            }
        }
    }

    /** Returns whether the region has objectives set by an admin and meets them all. */
    private boolean check(RegionKey region, World world, ObjectiveRewards rewards, long now) {
        ConservationService conservation = plugin.conservation();
        boolean any = false;
        boolean allMet = true;
        for (Map.Entry<ResourceKind, ConservationService.Objective> entry
                : conservation.objectives(region).entrySet()) {
            ResourceKind kind = entry.getKey();
            ConservationService.Objective goal = entry.getValue();
            if (!plugin.service().settings().isEnabled(kind)) {
                continue;
            }
            double fraction = plugin.service().fraction(region, kind, now);
            if (!goal.automatic()) {
                any = true;
                allMet &= fraction >= goal.target();
            }
            if (conservation.isPayable(region, kind, fraction, now, rewards.cooldownMillis())
                    && rewards.enabled()) {
                reached(region, kind, goal.target(), playersIn(world, region), rewards, now);
            }
        }
        return any && allMet;
    }

    private void reached(RegionKey region, ResourceKind kind, double target,
                         List<Player> present, ObjectiveRewards rewards, long now) {
        // Without contributions nobody knows who helped.
        boolean helpersOnly = rewards.helpersOnly()
                && plugin.playerSettings().contributionsEnabled();
        if (!helpersOnly && present.isEmpty()) {
            return; // wait until somebody is there
        }
        plugin.conservation().paid(region, kind, now);
        plugin.conservationChanged();
        plugin.worldLink().publish(Notice.news(present).chat(Component.text("Objective reached: "
                + kind.id() + " at " + Math.round(target * 100) + "% or more.",
                NamedTextColor.GREEN)));
        if (helpersOnly) {
            plugin.helpers().helpers(region, kind)
                    .forEach(helper -> plugin.helpers().owe(helper, kind));
        } else {
            present.forEach(player -> reward(player, rewards));
        }
        plugin.helpers().clear(region, kind);
    }

    /** Looks at one resource per run, which spreads the work of scanning every region. */
    private void startAutomatic(ObjectiveRewards rewards, long now) {
        ResourceKind kind = ResourceKind.values()[nextKind++ % ResourceKind.values().length];
        ResourceParams params = plugin.service().settings().params(kind);
        if (params == null) {
            return;
        }
        double start = Math.min(params.depletedBelow(), rewards.automaticTarget());
        for (EcosystemService.Deficit deficit : plugin.service().deficits(kind, now, region -> true)) {
            RegionKey region = deficit.region();
            World world = deficit.fraction() < start ? plugin.trackedWorld(region) : null;
            if (world != null && plugin.conservation().startAutomatic(region, kind,
                    rewards.automaticTarget(), now, rewards.cooldownMillis())) {
                plugin.conservationChanged();
                plugin.worldLink().publish(Notice.news(playersIn(world, region)).chat(Component.text(
                        "New restoration goal for this area: " + kind.id() + " at "
                                + Math.round(rewards.automaticTarget() * 100) + "%. To help: "
                                + ResourceText.restoreHint(kind) + ".", NamedTextColor.AQUA)));
            }
        }
    }

    private List<Player> playersIn(World world, RegionKey region) {
        return world.getPlayers().stream()
                .filter(p -> plugin.regionAt(p.getLocation()).equals(region)).toList();
    }

    private void reward(Player player, ObjectiveRewards rewards) {
        if (rewards.experience() > 0) {
            player.giveExp(rewards.experience());
        }
        Server server = plugin.getServer();
        for (String command : rewards.commands()) {
            String line = command.replace("{player}", player.getName());
            try {
                server.dispatchCommand(server.getConsoleSender(), line);
            } catch (CommandException e) {
                // One broken command must not cost players the rest of the reward.
                plugin.getLogger().log(Level.WARNING, "Objective reward failed: " + line, e);
            }
        }
    }
}
