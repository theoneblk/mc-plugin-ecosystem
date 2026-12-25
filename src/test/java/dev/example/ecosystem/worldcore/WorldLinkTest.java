package dev.example.ecosystem.worldcore;

import dev.example.worldcore.api.ApiVersion;
import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Namespace;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.WorldCore;
import dev.example.worldcore.testing.FakeWorldCore;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorldLinkTest {

    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final Plugin plugin = mock(Plugin.class);
    private final Server server = mock(Server.class);
    private final ServicesManager services = mock(ServicesManager.class);
    private final Logger logger = mock(Logger.class);
    private final FakeWorldCore core = new FakeWorldCore();

    @BeforeEach
    void setUp() {
        when(world.getUID()).thenReturn(worldId);
        when(plugin.getName()).thenReturn("Ecosystem");
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(logger);
        when(server.getServicesManager()).thenReturn(services);
        core.putRegion(region(UUID.randomUUID(), false, "Ashen Downs", new Key("worldcore", "forest"),
                new Box(0, 0, 0, 127, 255, 127), 0));
        core.putRegion(region(UUID.randomUUID(), true, "Ashen Village", WorldCore.SETTLEMENT,
                new Box(0, 0, 0, 31, 255, 31), 5));
    }

    private WorldLink connect(WorldCore service) {
        when(services.load(WorldCore.class)).thenReturn(service);
        return WorldLink.connect(plugin);
    }

    private Region region(UUID id, boolean overlay, String name, Key type, Box bounds, int priority) {
        return new Region(id, worldId, overlay, name, type, "worldcore", bounds, priority, 0L);
    }

    @Test
    void connectsToACompatibleWorldCore() {
        assertEquals(Optional.of("Ashen Downs"), connect(core).regionName(new Location(world, 10, 64, 20)));
    }

    @Test
    void refusesWhenWorldCoreIsNotRunning() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> connect(null));
        assertEquals("WorldCore is not running; see its startup error above.", e.getMessage());
    }

    @Test
    void refusesAnIncompatibleWorldCore() {
        WorldCore older = mock(WorldCore.class);
        when(older.apiVersion()).thenReturn("0.9.0");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> connect(older));
        assertTrue(e.getMessage().contains("0.9.0"));
        assertTrue(e.getMessage().contains(ApiVersion.CURRENT));
    }

    @Test
    void refusesANamespaceWorldCoreDoesNotGiveUs() {
        Plugin other = mock(Plugin.class);
        when(other.getName()).thenReturn("Ecosystem");
        when(other.isEnabled()).thenReturn(true);
        core.claim(other);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> connect(core));
        assertTrue(e.getMessage().contains("ecosystem"));
        assertTrue(e.getMessage().contains("held by the enabled plugin"));
    }

    @Test
    void namesTheRegionAtALocation() {
        WorldLink link = connect(core);
        assertEquals(Optional.of("Ashen Downs"), link.regionName(new Location(world, 10, 64, 20)));
    }

    @Test
    void givesNoNameOutsideAnyRegion() {
        WorldLink link = connect(core);
        assertEquals(Optional.empty(), link.regionName(new Location(world, 200, 64, 20)));
    }

    @Test
    void givesNoNameWithoutAWorld() {
        WorldLink link = connect(core);
        assertEquals(Optional.empty(), link.regionName(new Location(null, 10, 64, 20)));
    }

    @Test
    void settlementInARegionIsNamedWithIt() {
        WorldLink link = connect(core);
        assertEquals(Optional.of("Ashen Village in Ashen Downs"),
                link.settlementName(new Location(world, 10, 64, 20)));
    }

    @Test
    void givesNoSettlementOutsideAnySettlement() {
        WorldLink link = connect(core);
        assertEquals(Optional.empty(), link.settlementName(new Location(world, 100, 64, 100)));
        assertEquals(Optional.of("Ashen Downs"), link.regionName(new Location(world, 100, 64, 100)));
    }

    @Test
    void worldCoreFailuresAreLoggedOnceAndGiveNoNameOrSettlement() {
        WorldCore broken = mock(WorldCore.class);
        Namespace namespace = mock(Namespace.class);
        when(broken.apiVersion()).thenReturn(ApiVersion.CURRENT);
        when(broken.claim(plugin)).thenReturn(namespace);
        WorldLink link = connect(broken);
        when(broken.baseRegion(any(UUID.class), anyInt(), anyInt()))
                .thenThrow(new IllegalStateException("base lookup failed"));
        when(broken.settlement(any(UUID.class), anyInt(), anyInt(), anyInt()))
                .thenThrow(new IllegalStateException("settlement lookup failed"));

        Location at = new Location(world, 10, 64, 20);
        for (int i = 0; i < 2; i++) {
            assertEquals(Optional.empty(), link.regionName(at));
            assertEquals(Optional.empty(), link.settlementName(at));
        }
        verify(logger, times(1)).log(eq(Level.WARNING), contains("read the region name"), any(Throwable.class));
        verify(logger, times(1)).log(eq(Level.WARNING), contains("read the settlement name"),
                any(Throwable.class));
    }
}
