package dev.example.ecosystem.command;

import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.service.ContributionService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Output of /ecosystem me and /ecosystem top. */
final class ContributionReport {

    private static final int TOP = 10;
    private static final Component EXPLANATION = Component.text(
            "Points are restored minus harvested; 100 = one whole region.",
            NamedTextColor.DARK_GRAY);

    private ContributionReport() {
    }

    static List<Component> personal(ContributionService contributions, UUID player,
                                    Map<ResourceKind, ResourceParams> resources) {
        List<Component> out = new ArrayList<>();
        out.add(Component.text("Your contributions", NamedTextColor.GOLD));
        for (ResourceKind kind : resources.keySet()) {
            Contribution total = contributions.total(player, kind);
            if (!total.equals(Contribution.NONE)) {
                out.add(Component.text(kind.displayName() + ": restored "
                        + Math.round(total.restored()) + " \u00B7 harvested "
                        + Math.round(total.harvested()), NamedTextColor.WHITE));
            }
        }
        if (out.size() == 1) {
            out.add(Component.text("Nothing yet. /ecosystem shows how to help a region.",
                    NamedTextColor.GRAY));
            return out;
        }
        double points = contributions.points(player, resources);
        out.add(Component.text("Total: " + format(points) + " points",
                points >= 0 ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        out.add(EXPLANATION);
        return out;
    }

    /** @param names gives the name to show for a player */
    static List<Component> top(ContributionService contributions,
                               Map<ResourceKind, ResourceParams> resources, Function<UUID, String> names) {
        List<Component> out = new ArrayList<>();
        out.add(Component.text("Ecosystem \u2014 top restorers"
                + (resources.size() == 1
                        ? ", " + resources.keySet().iterator().next().displayName() : ""),
                NamedTextColor.GOLD));
        List<ContributionService.Standing> standings = contributions.top(resources, TOP);
        if (standings.isEmpty()) {
            out.add(Component.text("Nobody has restored more than they harvested yet.",
                    NamedTextColor.GRAY));
            return out;
        }
        for (int i = 0; i < standings.size(); i++) {
            out.add(Component.text((i + 1) + ". " + names.apply(standings.get(i).player()) + " "
                    + format(standings.get(i).points()), NamedTextColor.GREEN));
        }
        out.add(EXPLANATION);
        return out;
    }

    private static String format(double points) {
        return String.format(Locale.ROOT, "%+.1f", points);
    }
}
