package dev.example.ecosystem.worldcore;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.HealthPolicy;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.service.ConservationService;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.worldcore.api.ApiVersion;
import dev.example.worldcore.api.Attackers;
import dev.example.worldcore.api.BackupPart;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.Condition;
import dev.example.worldcore.api.EntryFragment;
import dev.example.worldcore.api.FailureLog;
import dev.example.worldcore.api.HistoryEvent;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Namespace;
import dev.example.worldcore.api.Notice;
import dev.example.worldcore.api.PropertyKey;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.WorldCore;
import dev.example.worldcore.api.actionbar.ActionBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Connects Ecosystem to WorldCore: region names, shared messages, and published region facts.
 *
 * <p>Every method is called on the server main thread. WorldCore is a hard dependency, so this
 * class is always loaded; the RegionCells class is the only other one that uses the WorldCore API.
 *
 * <p>A WorldCore failure is logged once per kind of operation and then treated as if nothing
 * was there: no name, no message, nothing published. Ecosystem keeps running.
 */
public final class WorldLink {

    private static final String NAMESPACE = "ecosystem";
    static final PropertyKey<Double> HEALTH =
            new PropertyKey<>(new Key(NAMESPACE, "health"), Double.class);
    static final Key RESERVE = new Key(NAMESPACE, "reserve");
    static final Key OBJECTIVE = new Key(NAMESPACE, "objective");
    static final Key STATUS = new Key(NAMESPACE, "status");
    static final Key DEPLETED = new Key(NAMESPACE, "resource_depleted");
    static final Key RECOVERED = new Key(NAMESPACE, "resource_recovered");

    private final WorldCore core;
    private final Namespace namespace;
    private final FailureLog failures;
    private EcosystemPlugin ecosystem;
    private RegionCells regionCells;

    private WorldLink(WorldCore core, Namespace namespace, Logger logger) {
        this.core = core;
        this.namespace = namespace;
        this.failures = new FailureLog(logger);
    }

    /**
     * Connects to WorldCore, which {@code depend} in plugin.yml enables first, and claims the
     * Ecosystem namespace.
     *
     * @param plugin this plugin
     * @return the link
     * @throws IllegalStateException if WorldCore did not start, its API version is incompatible,
     *     or it refuses the Ecosystem namespace
     */
    public static WorldLink connect(Plugin plugin) {
        WorldCore service = WorldCore.connect(plugin, ApiVersion.CURRENT);
        Namespace namespace = service.claim(plugin);
        return new WorldLink(service, namespace, plugin.getLogger());
    }

    /**
     * @param location where to look
     * @return the name of the base region that covers the location, or empty if no region covers
     *     it or WorldCore failed
     */
    public Optional<String> regionName(Location location) {
        if (location.getWorld() == null) {
            return Optional.empty();
        }
        return failures.get("read the region name", () -> core.baseRegion(location.getWorld().getUID(), location.getBlockX(),
                    location.getBlockZ()).map(Region::name),
                Optional.empty());
    }

    /**
     * @param location where to look
     * @return "settlement in region" when a settlement and a base region cover the location,
     *     the settlement's name alone when no base region does, or empty when no settlement covers
     *     it or WorldCore failed
     */
    public Optional<String> settlementName(Location location) {
        if (location.getWorld() == null) {
            return Optional.empty();
        }
        return failures.get("read the settlement name", () -> {
            UUID world = location.getWorld().getUID();
            int x = location.getBlockX();
            int y = location.getBlockY();
            int z = location.getBlockZ();
            return core.settlement(world, x, y, z).isEmpty() ? Optional.empty()
                    : core.placeName(world, x, y, z);
        }, Optional.empty());
    }

    /**
     * Shows a short message above the player's hotbar, under the Ecosystem namespace.
     *
     * @param player the player to tell
     * @param id a short identifier for the message, unique among Ecosystem's messages
     * @param text the text to show
     */
    public void showMessage(Player player, String id, Component text) {
        failures.run("show a message", () -> core.actionBar().show(
                new Key(NAMESPACE, id), player.getUniqueId(), text, ActionBar.NORMAL));
    }

    /**
     * Gives the link the Ecosystem state it publishes from, and registers the entry line.
     * Called once from onEnable, after the plugin's state is ready.
     *
     * @param plugin the running Ecosystem plugin
     */
    public void attach(EcosystemPlugin plugin) {
        this.ecosystem = plugin;
        this.regionCells = new RegionCells(core, plugin.service().settings().regionSizeChunks());
        EntryFragment status = this::describeStatus;
        failures.run("register the entry line", () -> namespace.registerFragment(STATUS, status));
    }

    /**
     * Publishes region health, reserves and objectives for every region.
     *
     * @param now the current time in epoch milliseconds
     */
    public void publishAll(long now) {
        failures.run("publish region health", () -> publishHealthAll(now));
        publishConservation(now);
    }

    /**
     * Publishes reserves and objectives for every region.
     *
     * @param now the current time in epoch milliseconds
     */
    public void publishConservation(long now) {
        failures.run("publish reserves and objectives", this::publishConditions);
    }

    /**
     * Publishes the health of the region that contains a cell.
     *
     * @param cell an Ecosystem region whose health changed
     * @param now the current time in epoch milliseconds
     */
    public void publishHealth(RegionKey cell, long now) {
        failures.run("publish region health", () -> {
            if (!ignored(cell.world())) {
                regionCells.ownerOf(cell).ifPresent(region -> writeHealth(region, true, now));
            }
        });
    }

    /**
     * Records a status crossing in the history of the base region that contains the cell.
     * Records nothing for a crossing into strained.
     *
     * @param crossing the status change
     * @param now the current time in epoch milliseconds
     */
    public void recordCrossing(EcosystemService.RegionCrossing crossing, long now) {
        Key type = crossing.to() == Status.DEPLETED ? DEPLETED
                : crossing.to() == Status.HEALTHY ? RECOVERED : null;
        if (type == null) {
            return;
        }
        failures.run("record a history event", () -> regionCells.ownerOf(crossing.region())
                .ifPresent(region -> namespace.record(new HistoryEvent(region.id(), type, now,
                        crossing.kind().displayName(), idempotencyKey(crossing, now)))));
    }

    /**
     * @param cell an Ecosystem region
     * @return the biome group of the base region that owns the cell, or empty if WorldCore has none
     *     there yet or failed
     */
    public Optional<BiomeGroup> biome(RegionKey cell) {
        return failures.get("read the region's biome", () -> regionCells.ownerOf(cell).map(region -> BiomeGroup.ofType(region.type())),
                Optional.empty());
    }

    /** Forgets cached region shapes, for example after a reload. */
    public void forgetRegions() {
        if (regionCells != null) {
            regionCells.clear();
        }
    }

    // ---------------------------------------------------------------- health

    /** Every base region that holds a tracked cell or already has health, in loaded worlds. */
    private void publishHealthAll(long now) {
        Set<UUID> worlds = new HashSet<>();
        for (World world : ecosystem.getServer().getWorlds()) {
            if (!ignored(world)) {
                worlds.add(world.getUID());
            }
        }
        Map<UUID, Region> tracked = new HashMap<>();
        for (RegionKey cell : ecosystem.service().trackedRegions()) {
            if (worlds.contains(cell.world())) {
                regionCells.ownerOf(cell).ifPresent(region -> tracked.put(region.id(), region));
            }
        }
        for (UUID world : worlds) {
            for (Region region : core.baseRegions(world)) {
                boolean hasTrackedCells = tracked.containsKey(region.id());
                if (hasTrackedCells || core.property(region.id(), HEALTH).isPresent()) {
                    writeHealth(region, hasTrackedCells, now);
                }
            }
        }
    }

    /**
     * Writes the mean health of a region: over its cells and every enabled resource, untracked
     * cells counting as 1.0. Clears the property if no resource is enabled.
     */
    private void writeHealth(Region region, boolean tracked, long now) {
        List<ResourceKind> kinds = enabledKinds();
        if (kinds.isEmpty()) {
            namespace.clearProperty(region.id(), HEALTH);
            return;
        }
        double health = tracked ? meanHealth(regionCells.of(region), kinds, now) : 1.0;
        namespace.setProperty(region.id(), HEALTH, health);
    }

    private double meanHealth(List<RegionKey> cells, Collection<ResourceKind> kinds, long now) {
        if (cells.isEmpty()) {
            return 1.0;
        }
        double sum = 0;
        for (RegionKey cell : cells) {
            for (ResourceKind kind : kinds) {
                sum += ecosystem.service().fraction(cell, kind, now);
            }
        }
        return sum / ((double) cells.size() * kinds.size());
    }

    // ------------------------------------------------------------ conditions

    /**
     * Reserves and objectives for every base region of every world that has any. Both maps are
     * complete, so regions that lost theirs drop out of them.
     */
    private void publishConditions() {
        ConservationService conservation = ecosystem.conservation();
        EcosystemSettings settings = ecosystem.service().settings();
        Map<UUID, String> reserves = new HashMap<>();
        Map<UUID, String> objectives = new HashMap<>();
        for (UUID world : conservation.worlds()) {
            for (Region region : core.baseRegions(world)) {
                List<RegionKey> cells = regionCells.of(region);
                int reserved = 0;
                Map<ResourceKind, List<Double>> targets = new HashMap<>();
                for (RegionKey cell : cells) {
                    if (conservation.isReserve(cell)) {
                        reserved++;
                    }
                    conservation.objectives(cell).forEach((kind, goal) -> {
                        if (settings.isEnabled(kind)) {
                            targets.computeIfAbsent(kind, k -> new ArrayList<>()).add(goal.target());
                        }
                    });
                }
                if (reserved > 0) {
                    reserves.put(region.id(), reserved + "/" + cells.size() + " cells");
                }
                String text = objectiveText(targets);
                if (!text.isEmpty()) {
                    objectives.put(region.id(), text);
                }
            }
        }
        namespace.replaceConditions(RESERVE, reserves);
        namespace.replaceConditions(OBJECTIVE, objectives);
    }

    /** "fish 40%, forest 60%": the mean target of each kind, in declaration order, at most 1024 characters. */
    private static String objectiveText(Map<ResourceKind, List<Double>> targets) {
        StringBuilder text = new StringBuilder();
        for (ResourceKind kind : ResourceKind.values()) {
            List<Double> values = targets.get(kind);
            if (values == null) {
                continue;
            }
            double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            String item = kind.id() + " " + Math.round(mean * 100) + "%";
            String next = text.isEmpty() ? item : ", " + item;
            if (text.length() + next.length() > Condition.MAX_VALUE_LENGTH) {
                break;
            }
            text.append(next);
        }
        return text.toString();
    }

    // ------------------------------------------------------------- fragment

    /**
     * The entry line for a base region: the worst resource, by its own thresholds. Shown only
     * when Ecosystem's entry-notices setting is on; WorldCore decides per player whether it is shown.
     */
    private Component describeStatus(UUID playerId, Region region) {
        return failures.get("describe the region's status", () -> {
            if (region.overlay()) {
                return null;
            }
            Player player = ecosystem.getServer().getPlayer(playerId);
            if (player == null || !wantsEntryLine(player)) {
                return null;
            }
            List<RegionKey> cells = regionCells.of(region);
            ResourceKind worstKind = null;
            Status worst = Status.HEALTHY;
            double worstMean = 0;
            for (ResourceKind kind : enabledKinds()) {
                double mean = meanHealth(cells, List.of(kind), System.currentTimeMillis());
                Status status = HealthPolicy.classify(mean, ecosystem.service().settings().params(kind));
                if (status == Status.HEALTHY) {
                    continue;
                }
                if (worstKind == null || status.ordinal() > worst.ordinal()
                        || (status == worst && mean < worstMean)) {
                    worstKind = kind;
                    worst = status;
                    worstMean = mean;
                }
            }
            if (worstKind == null) {
                return null;
            }
            return Component.text(worstKind.displayName() + " " + worst.label().toLowerCase(Locale.ROOT),
                    worst == Status.DEPLETED ? NamedTextColor.RED : NamedTextColor.YELLOW);
        }, null);
    }

    // --------------------------------------------------------------- helpers

    /** Entry lines are for players with the status permission, outside ignored worlds and modes. */
    private boolean wantsEntryLine(Player player) {
        return ecosystem.playerSettings().noticesEnabled()
                && canSeeStatus(player);
    }

    private boolean canSeeStatus(Player player) {
        EcosystemSettings settings = ecosystem.service().settings();
        return player.hasPermission("ecosystem.status")
                && !settings.isWorldIgnored(player.getWorld().getName())
                && !settings.isGameModeIgnored(player.getGameMode().name());
    }

    private List<ResourceKind> enabledKinds() {
        EcosystemSettings settings = ecosystem.service().settings();
        return Arrays.stream(ResourceKind.values()).filter(settings::isEnabled).toList();
    }

    private boolean ignored(UUID world) {
        World loaded = ecosystem.getServer().getWorld(world);
        return loaded != null && ignored(loaded);
    }

    private boolean ignored(World world) {
        return ecosystem.service().settings().isWorldIgnored(world.getName());
    }

    private static String idempotencyKey(EcosystemService.RegionCrossing crossing, long now) {
        RegionKey cell = crossing.region();
        return cell.world() + ":" + cell.rx() + ":" + cell.rz() + ":" + crossing.kind().id()
                + ":" + crossing.to().name() + ":" + now;
    }

    /** Who is behind damage, a kill or an explosion. */
    public Attackers attackers() {
        return core.attackers();
    }

    /** The name a player last joined with, or their id if it is not known. */
    public String nameOf(UUID player) {
        return core.playerName(player).orElseGet(player::toString);
    }

    /** Adds the plugin's database to WorldCore's backups. */
    public void includeInBackup(Plugin plugin, BackupPart part) {
        core.includeInBackup(plugin, part);
    }

    /** Tells players something; WorldCore decides who sees it. */
    public void publish(Notice notice) {
        failures.run("publish a notice", () -> core.publish(notice));
    }

    public void refreshSidebars(boolean enabled) {
        long now = System.currentTimeMillis();
        List<ResourceKind> kinds = enabled ? enabledKinds() : List.of();
        for (Player player : ecosystem.getServer().getOnlinePlayers()) {
            if (kinds.isEmpty() || !canSeeStatus(player)) {
                updateSidebar(player.getUniqueId(), List.of());
                continue;
            }
            RegionKey cell = ecosystem.regionAt(player.getLocation());
            long health = Math.round(100 * meanHealth(List.of(cell), kinds, now));
            updateSidebar(player.getUniqueId(), List.of(
                    Component.text("Region " + cell.rx() + ", " + cell.rz()),
                    Component.text("Health " + health + "%", NamedTextColor.AQUA)));
        }
    }

    private void updateSidebar(UUID player, List<Component> lines) {
        failures.run("update the sidebar", () -> {
            if (lines.isEmpty()) {
                core.sidebar().clearSection(STATUS, player);
            } else {
                core.sidebar().setSection(STATUS, player, Component.text("Ecosystem", NamedTextColor.GOLD), lines);
            }
        });
    }
}
