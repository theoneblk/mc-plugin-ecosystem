package dev.example.ecosystem.command;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.service.ResourceView;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the regions around a player, north up, one colored cell each. Hovering
 * over a cell shows where it is and how its resources are doing.
 */
final class RegionMap {

    /** Regions shown in each direction from the player's own. */
    static final int RADIUS = 4;

    private static final String CELL = "\u25A0";
    private static final String HERE = "\u25C6";

    private RegionMap() {
    }

    /** @param only the resource to color by, or null for the least healthy one */
    static List<Component> render(
            EcosystemPlugin plugin, RegionKey center, ResourceKind only, long now) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("Ecosystem map \u2014 "
                + (only == null ? "least healthy resource" : only.displayName())
                + ", north is up", NamedTextColor.GOLD));
        for (int dz = -RADIUS; dz <= RADIUS; dz++) {
            TextComponent.Builder row = Component.text();
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                RegionKey key = new RegionKey(center.world(), center.rx() + dx, center.rz() + dz);
                row.append(cell(plugin, key, key.equals(center), only, now));
            }
            lines.add(row.build());
        }
        lines.add(Component.text()
                .append(Component.text(HERE + " you  ", NamedTextColor.WHITE))
                .append(Component.text(CELL + " healthy  ", color(Status.HEALTHY)))
                .append(Component.text(CELL + " strained  ", color(Status.STRAINED)))
                .append(Component.text(CELL + " depleted  ", color(Status.DEPLETED)))
                .append(Component.text(CELL + " untouched", NamedTextColor.DARK_GRAY))
                .build());
        return lines;
    }

    private static Component cell(
            EcosystemPlugin plugin, RegionKey key, boolean here, ResourceKind only, long now) {
        int size = plugin.service().settings().regionSizeChunks();
        TextComponent.Builder hover = Component.text()
                .content("Around " + center(key.rx(), size) + ", " + center(key.rz(), size));
        if (plugin.conservation().isReserve(key)) {
            hover.append(Component.newline())
                    .append(Component.text("Protected reserve", NamedTextColor.AQUA));
        }
        ResourceView worst = null;
        for (ResourceView resource : plugin.service().view(key, now).resources()) {
            if (!resource.tracked() || (only != null && resource.kind() != only)) {
                continue;
            }
            hover.append(Component.newline()).append(Component.text(
                    resource.kind().displayName() + " " + Math.round(resource.fraction() * 100)
                            + "% " + resource.status().label(), color(resource.status())));
            // By status first: thresholds differ, so 40% of one can be worse than 30% of another.
            if (worst == null || resource.status().compareTo(worst.status()) > 0
                    || (resource.status() == worst.status()
                            && resource.fraction() < worst.fraction())) {
                worst = resource;
            }
        }
        if (worst == null) {
            hover.append(Component.newline())
                    .append(Component.text("Untouched", NamedTextColor.GRAY));
        }
        TextColor color = worst == null ? NamedTextColor.DARK_GRAY : color(worst.status());
        return Component.text(here ? HERE : CELL, color)
                .hoverEvent(HoverEvent.showText(hover.build()));
    }

    /** The middle block coordinate of a region. */
    static int center(int regionCoord, int sizeChunks) {
        return RegionGrid.minBlock(regionCoord, sizeChunks) + sizeChunks * 8;
    }

    static NamedTextColor color(Status status) {
        return switch (status) {
            case HEALTHY -> NamedTextColor.GREEN;
            case STRAINED -> NamedTextColor.YELLOW;
            case DEPLETED -> NamedTextColor.RED;
        };
    }
}
