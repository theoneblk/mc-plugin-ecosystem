package dev.example.ecosystem.command;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.OrePolicy;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.ResourceText;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.domain.TextCharts;
import dev.example.ecosystem.service.RegionSummary;
import dev.example.ecosystem.service.RegionView;
import dev.example.ecosystem.service.ResourceView;
import dev.example.worldcore.api.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * /ecosystem and its subcommands; see README.md for the list.
 *
 * <p>Output is built here; all numbers come from the service.
 */
public final class EcosystemCommand implements TabExecutor {

    private static final String ADMIN = "ecosystem.admin";
    private static final String STATUS = "ecosystem.status";
    private static final String MAP = "ecosystem.map";
    private static final String CONTRIBUTIONS = "ecosystem.contributions";
    private static final int BAR_WIDTH = 10;

    private final EcosystemPlugin plugin;

    public EcosystemCommand(EcosystemPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "status" -> status(sender);
            case "map" -> map(sender, args);
            case "me" -> me(sender);
            case "top" -> top(sender, args);
            case "notices" -> notices(sender);
            case "list" -> list(sender, args);
            case "set" -> set(sender, args);
            case "reload" -> reload(sender);
            case "reserve" -> reserve(sender, args);
            case "objective" -> objective(sender, args);
            default -> Commands.error(sender, "Usage: /" + label + " [status|map|me|top|notices|list|set|reserve|objective|reload]");
        }
        return true;
    }

    // ----------------------------------------------------------------- status

    private void status(CommandSender sender) {
        Player player = Commands.player(sender, STATUS);
        if (player == null || isUntracked(player)) {
            return;
        }
        RegionKey key = plugin.regionAt(player.getLocation());
        int size = plugin.service().settings().regionSizeChunks();
        RegionView view = plugin.service().view(key, System.currentTimeMillis());

        String name = regionName(player).orElse(null);
        sender.sendMessage(Component.text(statusHeading(name, key.rx(), key.rz()),
                NamedTextColor.GOLD, TextDecoration.BOLD));
        settlementName(player).ifPresent(settlement -> Commands.reply(sender, "Settlement: " + settlement, NamedTextColor.GOLD));
        Commands.info(sender, "Blocks " + RegionGrid.minBlock(key.rx(), size) + ", "
                        + RegionGrid.minBlock(key.rz(), size) + " to "
                        + RegionGrid.maxBlock(key.rx(), size) + ", "
                        + RegionGrid.maxBlock(key.rz(), size)
                        + ". Values are simulated estimates.");

        if (plugin.conservation().isReserve(key)) {
            Commands.reply(sender, "Protected reserve", NamedTextColor.AQUA);
        }
        for (ResourceView resource : view.resources()) {
            sender.sendMessage(resourceLine(resource));
            if (resource.tracked()) {
                Commands.reply(sender, "   recent harvest " + format(resource.recentConsumption())
                                + " \u00B7 all-time " + format(resource.totalConsumed())
                                + " \u00B7 trend " + resource.trend().label(), NamedTextColor.DARK_GRAY);
            } else {
                Commands.reply(sender, "   untouched \u2014 nothing harvested here yet", NamedTextColor.DARK_GRAY);
            }
            if (resource.status() != Status.HEALTHY) {
                Commands.info(sender, "   to help: " + ResourceText.restoreHint(resource.kind()));
                plugin.service().millisUntil(key, resource.kind(), plugin.service().settings()
                                .params(resource.kind()).strainedBelow(), System.currentTimeMillis())
                        .ifPresent(millis -> Commands.info(sender, "   left alone: healthy in about " + duration(millis)));
                long faster = Math.round(
                        100 * (plugin.service().neighborFactor(key, resource.kind()) - 1));
                if (faster > 0) {
                    Commands.reply(sender, "   healthy land nearby: recovers "
                            + faster + "% faster", NamedTextColor.DARK_GREEN);
                }
            }
        }
        plugin.conservation().objectives(key).forEach((kind, goal) -> {
            if (!plugin.service().settings().isEnabled(kind)) {
                return;
            }
            boolean met = plugin.service()
                    .fraction(key, kind, System.currentTimeMillis()) >= goal.target();
            Commands.reply(sender, (goal.automatic()
                    ? "Restoration goal: bring " + kind.id() + " to "
                    : "Objective: keep " + kind.id() + " at ")
                    + Math.round(goal.target() * 100) + "% or more - " + (met ? "met" : "not met"), met ? NamedTextColor.GREEN : NamedTextColor.RED);
        });
        if (plugin.service().isThriving(key)) {
            Commands.reply(sender, "All objectives met: this region recovers faster.", NamedTextColor.AQUA);
        }
        oreLines(sender, key);
    }

    private void map(CommandSender sender, String[] args) {
        Player player = Commands.player(sender, MAP);
        if (player == null || isUntracked(player)) {
            return;
        }
        ResourceKind only = null;
        if (args.length > 1) {
            only = enabledKind(sender, args[1]);
            if (only == null) {
                return;
            }
        }
        regionName(player).ifPresent(name -> Commands.reply(sender, "Region: " + name, NamedTextColor.GOLD));
        settlementName(player).ifPresent(settlement -> Commands.reply(sender, "Settlement: " + settlement, NamedTextColor.GOLD));
        RegionMap.render(plugin, plugin.regionAt(player.getLocation()), only,
                System.currentTimeMillis()).forEach(sender::sendMessage);
    }

    // ---------------------------------------------------------------- players

    private void me(CommandSender sender) {
        Player player = Commands.player(sender, CONTRIBUTIONS);
        if (player != null && contributionsEnabled(sender)) {
            ContributionReport.personal(plugin.contributions(), player.getUniqueId(),
                    plugin.service().settings().resources()).forEach(sender::sendMessage);
        }
    }

    private void top(CommandSender sender, String[] args) {
        if (!Commands.allowed(sender, CONTRIBUTIONS)) {
            return;
        }
        if (!contributionsEnabled(sender)) {
            return;
        }
        Map<ResourceKind, ResourceParams> resources = plugin.service().settings().resources();
        if (args.length > 1) {
            ResourceKind only = enabledKind(sender, args[1]);
            if (only == null) {
                return;
            }
            resources = Map.of(only, resources.get(only));
        }
        ContributionReport.top(plugin.contributions(), resources, plugin.worldLink()::nameOf)
                .forEach(sender::sendMessage);
    }

    private boolean contributionsEnabled(CommandSender sender) {
        boolean enabled = plugin.playerSettings().contributionsEnabled();
        if (!enabled) {
            Commands.info(sender, "Contributions are turned off on this server.");
        }
        return enabled;
    }

    /** Entry messages are WorldCore's; its own command turns them on and off for a player. */
    private void notices(CommandSender sender) {
        Commands.warn(sender, "Entry messages belong to WorldCore now. Use " + "/worldcore notices <on|off>.");
    }

    private void oreLines(CommandSender sender, RegionKey key) {
        OreSettings settings = plugin.ores().settings();
        if (!settings.enabled()) {
            return;
        }
        plugin.ores().view(key).forEach((ore, s) -> {
            OreSettings.Limit limit = settings.limits().get(ore);
            int target = limit == null ? 0 : OrePolicy.target(s.original(), limit.retention(), s.used() + 1);
            String next;
            if (s.pending() > 0) {
                next = s.pending() + " still to appear";
            } else if (target <= 0) {
                next = "no more regeneration";
            } else if (target <= Math.max(0, s.remaining())) {
                next = "not due yet, next refills to " + target;
            } else {
                next = "next refills to " + target;
            }
            Commands.info(sender, ore.id() + " " + Math.max(0, s.remaining()) + "/"
                    + s.original() + " \u00B7 " + next);
        });
    }

    // ----------------------------------------------------------- conservation

    private void reserve(CommandSender sender, String[] args) {
        Player player = Commands.player(sender, ADMIN);
        if (player == null) {
            return;
        }
        String choice = onOrOff(args);
        if (choice == null) {
            Commands.error(sender, "Usage: /ecosystem reserve <on|off>");
            return;
        }
        RegionKey key = plugin.regionAt(player.getLocation());
        plugin.conservation().setReserve(key, choice.equals("on"));
        plugin.conservationChanged();
        audit(player, "turned reserve " + choice, key);
        Commands.success(sender, "Reserve " + choice + " for this region.");
        if (choice.equals("off") && plugin.conservation().isReserve(key)) {
            Commands.warn(sender, "It stays protected because it is around spawn "
                    + "(spawn-protection in server.properties).");
        }
    }

    private void objective(CommandSender sender, String[] args) {
        Player player = Commands.player(sender, ADMIN);
        if (player == null || isUntracked(player)) {
            return;
        }
        ResourceKind kind = args.length == 3
                ? ResourceKind.fromId(args[1])
                        .filter(id -> plugin.service().settings().isEnabled(id)).orElse(null)
                : null;
        Double target = null;
        boolean valid = kind != null;
        if (valid && !args[2].equalsIgnoreCase("clear")) {
            try {
                double percent = Double.parseDouble(args[2]);
                valid = percent >= 0 && percent <= 100;
                target = percent / 100.0;
            } catch (NumberFormatException e) {
                valid = false;
            }
        }
        if (!valid) {
            Commands.error(sender, "Usage: /ecosystem objective <resource> <0-100|clear>");
            return;
        }
        RegionKey key = plugin.regionAt(player.getLocation());
        plugin.conservation().setObjective(key, kind, target);
        plugin.conservationChanged();
        if (target == null) {
            plugin.helpers().clear(key, kind);
        }
        audit(player, target == null ? "cleared the " + kind.id() + " objective"
                : "set the " + kind.id() + " objective to " + args[2] + "%", key);
        Commands.success(sender, "Objective updated.");
    }

    /** The WorldCore region name at the player's location, if WorldCore names it. */
    private Optional<String> regionName(Player player) {
        return plugin.worldLink().regionName(player.getLocation());
    }

    /** "Settlement in region" at the player's location, if WorldCore has a settlement there. */
    private Optional<String> settlementName(Player player) {
        return plugin.worldLink().settlementName(player.getLocation());
    }

    /** The heading of /ecosystem: the region name first when there is one. */
    static String statusHeading(String regionName, int rx, int rz) {
        String name = regionName == null ? "" : regionName + ", ";
        return "Ecosystem \u2014 " + name + "region (" + rx + ", " + rz + ")";
    }

    private static Component resourceLine(ResourceView r) {
        NamedTextColor color = RegionMap.color(r.status());
        String label = r.recovering() ? "Recovering" : r.status().label();
        return Component.text()
                .append(Component.text(pad(r.kind().displayName(), 9), NamedTextColor.WHITE))
                .append(Component.text(TextCharts.bar(r.fraction(), BAR_WIDTH) + " ", color))
                .append(Component.text(Math.round(r.fraction() * 100) + "% ", color))
                .append(Component.text(label + " " + r.trend().symbol() + " ", color))
                .append(Component.text(TextCharts.sparkline(r.history()), NamedTextColor.AQUA))
                .build();
    }

    // ------------------------------------------------------------------- list

    private void list(CommandSender sender, String[] args) {
        if (!Commands.allowed(sender, ADMIN)) {
            return;
        }
        ResourceKind only = args.length < 2 ? null : enabledKind(sender, args[1]);
        if (args.length >= 2 && only == null) {
            return;
        }
        List<RegionSummary> worst = plugin.service().worst(System.currentTimeMillis(), 10, only);
        Commands.reply(sender, "Ecosystem \u2014 " + plugin.service().regionCount()
                + " tracked regions; least healthy first", NamedTextColor.GOLD);
        if (worst.isEmpty()) {
            Commands.info(sender, "Nothing has been harvested yet.");
            return;
        }
        int size = plugin.service().settings().regionSizeChunks();
        for (RegionSummary s : worst) {
            Commands.reply(sender, worldName(s.key().world()) + " around " + RegionMap.center(s.key().rx(), size)
                            + ", " + RegionMap.center(s.key().rz(), size) + ": "
                            + s.kind().id() + " " + Math.round(s.fraction() * 100) + "% "
                            + s.status().label(), RegionMap.color(s.status()));
        }
    }

    // -------------------------------------------------------------------- set

    private void set(CommandSender sender, String[] args) {
        Player player = Commands.player(sender, ADMIN);
        if (player == null || isUntracked(player)) {
            return;
        }
        if (args.length != 3) {
            Commands.error(sender, "Usage: /ecosystem set <resource> <0-100>");
            return;
        }
        ResourceKind kind = enabledKind(sender, args[1]);
        if (kind == null) {
            return;
        }
        double percent;
        try {
            percent = Double.parseDouble(args[2]);
        } catch (NumberFormatException e) {
            percent = Double.NaN;
        }
        if (Double.isNaN(percent) || percent < 0 || percent > 100) {
            Commands.error(sender, "Percent must be a number from 0 to 100.");
            return;
        }
        RegionKey key = plugin.regionAt(player.getLocation());
        plugin.service().setFraction(key, kind, percent / 100.0, System.currentTimeMillis());
        audit(player, "set " + kind.id() + " health to " + percent + "%", key);
        Commands.success(sender, "Set " + kind.displayName() + " in this region to " + format(percent) + "%.");
    }

    // ----------------------------------------------------------------- reload

    private void reload(CommandSender sender) {
        if (Commands.allowed(sender, ADMIN)) {
            Commands.reload(sender, plugin::reloadSettings);
        }
    }

    // ----------------------------------------------------------- tab complete

    @Override
    public List<String> onTabComplete(
            CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        boolean admin = sender.hasPermission(ADMIN);
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            if (sender.hasPermission(STATUS)) {
                out.addAll(List.of("status", "notices"));
            }
            if (sender.hasPermission(MAP)) {
                out.add("map");
            }
            if (sender.hasPermission(CONTRIBUTIONS)) {
                out.addAll(List.of("me", "top"));
            }
            if (admin) {
                out.addAll(List.of("list", "set", "reserve", "objective", "reload"));
            }
        } else if (args.length == 2 && offersResourceIds(sender, sub)) {
            for (ResourceKind kind : plugin.service().settings().resources().keySet()) {
                out.add(kind.id());
            }
        } else if (args.length == 2 && offersOnOff(sender, sub)) {
            out.addAll(List.of("on", "off"));
        } else if (args.length == 3 && admin && sub.equals("objective")) {
            out.add("clear");
        }
        return Commands.complete(out, args.length == 0 ? "" : args[args.length - 1]);
    }

    // ---------------------------------------------------------------- helpers

    /** The only argument if it is "on" or "off", otherwise null. */
    private static String onOrOff(String[] args) {
        String choice = args.length == 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        return choice.equals("on") || choice.equals("off") ? choice : null;
    }

    /** Whether tab completion offers resource ids after {@code sub}, for this sender. */
    private static boolean offersResourceIds(CommandSender sender, String sub) {
        return switch (sub) {
            case "map" -> sender.hasPermission(MAP);
            case "top" -> sender.hasPermission(CONTRIBUTIONS);
            case "list", "set", "objective" -> sender.hasPermission(ADMIN);
            default -> false;
        };
    }

    /** Whether tab completion offers on/off after {@code sub}, for this sender. */
    private static boolean offersOnOff(CommandSender sender, String sub) {
        return switch (sub) {
            case "reserve" -> sender.hasPermission(ADMIN);
            default -> false;
        };
    }

    private boolean isUntracked(Player player) {
        boolean ignored = plugin.service().settings().isWorldIgnored(player.getWorld().getName());
        if (ignored) {
            Commands.info(player, "Ecosystem does not track this world.");
        }
        return ignored;
    }

    private ResourceKind enabledKind(CommandSender sender, String id) {
        ResourceKind kind = ResourceKind.fromId(id).orElse(null);
        if (kind == null || !plugin.service().settings().isEnabled(kind)) {
            Commands.error(sender, "Unknown or disabled resource '" + id + "'.");
            return null;
        }
        return kind;
    }

    private void audit(Player player, String action, RegionKey key) {
        plugin.getLogger().info(player.getName() + " " + action + " in region (" + key.rx()
                + ", " + key.rz() + ") of " + player.getWorld().getName());
    }

    private static String worldName(UUID id) {
        World world = Bukkit.getWorld(id);
        return world != null ? world.getName() : id.toString().substring(0, 8);
    }

    /** Hours up to two days, then days; an estimate deserves no more precision. */
    private static String duration(long millis) {
        long hours = Math.max(1, Math.round(millis / 3_600_000.0));
        return hours == 1 ? "1 hour" : hours < 48 ? hours + " hours"
                : Math.round(hours / 24.0) + " days";
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String pad(String text, int width) {
        StringBuilder out = new StringBuilder(text);
        while (out.length() < width) {
            out.append(' ');
        }
        return out.toString();
    }
}
