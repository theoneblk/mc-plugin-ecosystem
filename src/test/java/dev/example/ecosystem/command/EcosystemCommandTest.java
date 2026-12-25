package dev.example.ecosystem.command;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.ConservationService;
import dev.example.ecosystem.world.FakeWorld;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EcosystemCommandTest {

    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());
    private final EcosystemCommand command = new EcosystemCommand(fake.plugin);

    private Player player(String... permissions) {
        Player player = fake.player(GameMode.SURVIVAL);
        for (String permission : permissions) {
            when(player.hasPermission(permission)).thenReturn(true);
        }
        when(fake.plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        return player;
    }

    private static String output(Player player) {
        ArgumentCaptor<Component> sent = ArgumentCaptor.forClass(Component.class);
        verify(player, atLeast(0)).sendMessage(sent.capture());
        StringBuilder out = new StringBuilder();
        sent.getAllValues().forEach(message -> append(out, message));
        return out.toString();
    }

    private static void append(StringBuilder out, Component component) {
        if (component instanceof TextComponent text) {
            out.append(text.content());
        }
        component.children().forEach(child -> append(out, child));
        out.append('\n');
    }

    private void run(Player player, String... args) {
        command.onCommand(player, null, "eco", args);
    }

    @Test
    void adminCommandsNeedPermission() {
        Player guest = player("ecosystem.status");
        run(guest, "set", "fish", "10");
        run(guest, "reserve", "on");
        run(guest, "objective", "fish", "50");
        run(guest, "list");
        run(guest, "reload");
        assertEquals(1, fake.health(ResourceKind.FISH), 1e-9);
        assertFalse(fake.conservation.isReserve(fake.region));
        assertTrue(fake.conservation.objectives(fake.region).isEmpty());
        assertEquals(List.of("status", "notices"), command.onTabComplete(guest, null, "eco", new String[] {""}));
    }

    @Test
    void adminsCanSetReserveAndObjective() {
        Player admin = player("ecosystem.admin");
        run(admin, "set", "fish", "40");
        run(admin, "set", "soil", "abc");
        run(admin, "reserve", "on");
        run(admin, "objective", "fish", "80");
        run(admin, "objective", "soil", "180");
        assertEquals(0.4, fake.health(ResourceKind.FISH), 1e-9);
        assertEquals(1, fake.health(ResourceKind.SOIL), 1e-9);
        assertTrue(fake.conservation.isReserve(fake.region));
        assertEquals(Map.of(ResourceKind.FISH, new ConservationService.Objective(0.8, false)),
                fake.conservation.objectives(fake.region));
        run(admin, "objective", "fish", "clear");
        assertTrue(fake.conservation.objectives(fake.region).isEmpty());
    }

    @Test
    void statusShowsHowToHelpOnlyWhatNeedsIt() {
        fake.service.setFraction(fake.region, ResourceKind.SOIL, 0.2, System.currentTimeMillis());
        Player guest = player("ecosystem.status");
        run(guest);
        String text = output(guest);
        assertTrue(text.contains("20%"), text);
        assertTrue(text.contains("use bone meal on bare farmland"), text);
        assertFalse(text.contains("plant saplings"), text);
        assertFalse(text.contains("left alone"), "nothing regrows by itself in this fixture");
    }

    @Test
    void statusEstimatesWhenAResourceWillBeHealthyAgain() {
        fake.service.updateSettings(EcosystemSettings.defaults());
        fake.service.setFraction(fake.region, ResourceKind.FISH, 0.2, System.currentTimeMillis());
        Player guest = player("ecosystem.status");
        run(guest);
        String text = output(guest);
        // Logistic growth from 20% to 50% at 0.35 a day: ln(4) / 0.35.
        assertTrue(text.contains("left alone: healthy in about 4 days"), text);
    }

    @Test
    void mapColorsRegionsByTheirWorstOrTheChosenResource() {
        long now = System.currentTimeMillis();
        fake.service.setFraction(fake.region, ResourceKind.SOIL, 0.1, now);
        fake.service.setFraction(fake.region, ResourceKind.FISH, 0.9, now);
        List<Component> all = RegionMap.render(fake.plugin, fake.region, null, now);
        assertEquals(2 * RegionMap.RADIUS + 3, all.size()); // title, rows, legend
        List<Component> middle = all.get(RegionMap.RADIUS + 1).children();
        assertEquals(2 * RegionMap.RADIUS + 1, middle.size());
        Component here = middle.get(RegionMap.RADIUS);
        assertEquals(NamedTextColor.RED, here.color());
        assertEquals(NamedTextColor.DARK_GRAY, middle.get(0).color());
        StringBuilder hover = new StringBuilder();
        append(hover, (Component) here.hoverEvent().value());
        assertTrue(hover.toString().contains("Around 64, 64"), hover.toString());
        assertTrue(hover.toString().contains("Soil 10% Depleted"), hover.toString());

        assertEquals(NamedTextColor.GREEN, RegionMap.render(
                fake.plugin, fake.region, ResourceKind.FISH, now)
                .get(RegionMap.RADIUS + 1).children().get(RegionMap.RADIUS).color());
    }

    @Test
    void mapNeedsItsPermissionAndAKnownResource() {
        Player guest = player("ecosystem.status");
        run(guest, "map");
        assertTrue(output(guest).contains("do not have permission"));
        Player allowed = player("ecosystem.map");
        run(allowed, "map", "cheese");
        assertTrue(output(allowed).contains("Unknown or disabled resource"));
        run(allowed, "map", "fish");
        assertTrue(output(allowed).contains("Ecosystem map"));
        assertEquals(List.of("fish", "forest"),
                command.onTabComplete(allowed, null, "eco", new String[] {"map", "f"}));
    }

    @Test
    void listCanBeLimitedToOneResource() {
        long now = System.currentTimeMillis();
        fake.service.setFraction(fake.region, ResourceKind.SOIL, 0.1, now);
        fake.service.setFraction(fake.region, ResourceKind.FISH, 0.4, now);
        Player admin = player("ecosystem.admin");
        run(admin, "list", "fish");
        String text = output(admin);
        assertTrue(text.contains("fish 40%"), text);
        assertFalse(text.contains("soil 10%"), text);
        run(admin, "list");
        assertTrue(output(admin).contains("soil 10%"), output(admin));
        run(admin, "list", "cheese");
        assertTrue(output(admin).contains("Unknown or disabled resource"));
        assertEquals(List.of("fish", "forest"),
                command.onTabComplete(admin, null, "eco", new String[] {"list", "f"}));
    }

    @Test
    void consoleIsToldToUseTheCommandInGame() {
        CommandSender console = mock(CommandSender.class);
        when(console.hasPermission("ecosystem.admin")).thenReturn(true);
        command.onCommand(console, null, "eco", new String[] {"reserve", "on"});
        ArgumentCaptor<Component> sent = ArgumentCaptor.forClass(Component.class);
        verify(console).sendMessage(sent.capture());
        assertEquals("Only players can use this.", ((TextComponent) sent.getValue()).content());
    }

    @Test
    void contributionsAreShownPerPlayerAndRanked() {
        Player player = player("ecosystem.contributions");
        run(player, "me");
        assertTrue(output(player).contains("Nothing yet"));
        when(fake.plugin.worldLink().nameOf(player.getUniqueId())).thenReturn("Alex");
        fake.contributions.restored(player.getUniqueId(), ResourceKind.FISH, 30);
        fake.contributions.harvested(player.getUniqueId(), ResourceKind.FISH, 15);
        fake.contributions.harvested(player.getUniqueId(), ResourceKind.SOIL, 30);
        run(player, "me");
        assertTrue(output(player).contains("Fish: restored 30 \u00B7 harvested 15"), output(player));
        assertTrue(output(player).contains("Total: -1.0 points"), output(player));
        run(player, "top");
        assertTrue(output(player).contains("Nobody has restored more"));
        run(player, "top", "fish");
        assertTrue(output(player).contains("1. Alex +1.0"), output(player));
    }
}
