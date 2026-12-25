package dev.example.ecosystem;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.storage.ExtraData;
import dev.example.ecosystem.storage.H2EcosystemRepository;
import dev.example.ecosystem.storage.PendingWrites;
import dev.example.worldcore.api.ConfigException;
import dev.example.worldcore.api.StorageException;
import dev.example.worldcore.api.WorldCore;
import dev.example.worldcore.testing.FakeWorldCore;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Starts, reloads and stops the real plugin class on a mocked server. */
class EcosystemPluginTest {

    private final FakeWorldCore core = new FakeWorldCore();
    private static final Path BUNDLED = Path.of("src/main/resources/config.yml");

    @TempDir
    Path folder;

    private final Server server = mock(Server.class);
    private final PluginManager plugins = mock(PluginManager.class);
    private final RegionKey region = new RegionKey(UUID.randomUUID(), 1, 2);

    private EcosystemPlugin start() {
        when(server.getPluginManager()).thenReturn(plugins);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(server.getScheduler()).thenReturn(scheduler);
        ServicesManager services = mock(ServicesManager.class);
        when(server.getServicesManager()).thenReturn(services);
        when(services.load(WorldCore.class)).thenReturn(core);
        EcosystemPlugin plugin = mock(EcosystemPlugin.class, CALLS_REAL_METHODS);
        doReturn("Ecosystem").when(plugin).getName();
        doReturn(server).when(plugin).getServer();
        doReturn(folder.toFile()).when(plugin).getDataFolder();
        doReturn(Logger.getLogger("test")).when(plugin).getLogger();
        doReturn(null).when(plugin).getCommand("ecosystem");
        doAnswer(call -> Files.newInputStream(BUNDLED)).when(plugin).getResource("config.yml");
        doAnswer(call -> {
            if (!Files.exists(folder.resolve("config.yml"))) {
                Files.copy(BUNDLED, folder.resolve("config.yml"));
            }
            return null;
        }).when(plugin).saveDefaultConfig();
        plugin.onEnable();
        return plugin;
    }

    private void config(String yaml) throws IOException {
        Files.writeString(folder.resolve("config.yml"), yaml);
    }

    private void harvest(EcosystemPlugin plugin) {
        plugin.service().recordHarvest(region, ResourceKind.FOREST, 750, System.currentTimeMillis());
    }

    @Test
    void harvestsSurviveARestart() {
        EcosystemPlugin first = start();
        harvest(first);
        UUID player = UUID.randomUUID();
        first.contributions().restored(player, ResourceKind.FISH, 3);
        first.onDisable();
        EcosystemPlugin second = start();
        assertEquals(3, second.contributions().total(player, ResourceKind.FISH).restored());
        assertEquals(0.5, second.service().fraction(
                region, ResourceKind.FOREST, System.currentTimeMillis()), 1e-9);
        second.onDisable();
        verify(plugins, never()).disablePlugin(second);
    }

    private static final long DAY = 86_400_000L;

    private int treesLeft(EcosystemPlugin plugin) {
        return plugin.dailyLimits().remaining(
                region, ResourceKind.FOREST, 24, System.currentTimeMillis());
    }

    private List<ExtraData.DailyLimit> storedLimits() throws StorageException {
        try (H2EcosystemRepository repo =
                     new H2EcosystemRepository(folder.resolve("data").resolve("ecosystem"))) {
            return repo.loadExtra().dailyLimits();
        }
    }

    @Test
    void dailyLimitsSurviveARestartOnTheSameDay() throws StorageException {
        long started = System.currentTimeMillis() - DAY / 2;
        EcosystemPlugin first = start();
        first.dailyLimits().spend(region, ResourceKind.FOREST, 20, started);
        first.onDisable();
        EcosystemPlugin second = start();
        assertEquals(4, treesLeft(second));
        second.dailyLimits().spend(region, ResourceKind.FOREST, 3, System.currentTimeMillis());
        second.onDisable();
        // The day still ends 24 hours after it began, not after the restart.
        assertEquals(List.of(new ExtraData.DailyLimit(region, ResourceKind.FOREST, started, 23)),
                storedLimits());
    }

    @Test
    void dailyLimitsFromAnEarlierDayAreIgnoredAndDeleted() throws StorageException {
        Path data = folder.resolve("data");
        ExtraData old = ExtraData.empty();
        old.dailyLimits().add(new ExtraData.DailyLimit(
                region, ResourceKind.FOREST, System.currentTimeMillis() - DAY, 24));
        start().onDisable();
        try (H2EcosystemRepository repo = new H2EcosystemRepository(data.resolve("ecosystem"))) {
            repo.write(new PendingWrites(List.of(), List.of(), 0, old));
        }
        assertEquals(old.dailyLimits(), storedLimits());

        EcosystemPlugin plugin = start();
        assertEquals(24, treesLeft(plugin));
        plugin.onDisable();
        assertEquals(List.of(), storedLimits());
    }

    @Test
    void theRegionSizeCanChangeUntilDataIsStored() throws IOException {
        start().onDisable();
        config("global: {region: {size-chunks: 4}}");
        EcosystemPlugin plugin = start();
        assertEquals(4, plugin.service().settings().regionSizeChunks());
        harvest(plugin);
        plugin.onDisable();

        config("global: {region: {size-chunks: 16}}");
        plugin = start();
        assertEquals(4, plugin.service().settings().regionSizeChunks());
        plugin.onDisable();
    }

    @Test
    void aBrokenFileStopsStartupAndLeavesARunningPluginAlone() throws Exception {
        config("global: {ignored-worlds: [lobby]}");
        EcosystemPlugin plugin = start();
        config("global:\n\tignored-worlds: []");
        assertThrows(ConfigException.class, plugin::reloadSettings);
        assertTrue(plugin.service().settings().isWorldIgnored("lobby"));
        config("global: {ignored-worlds: [hub]}");
        plugin.reloadSettings();
        assertTrue(plugin.service().settings().isWorldIgnored("hub"));
        plugin.onDisable();

        config("global:\n\tignored-worlds: []");
        EcosystemPlugin broken = start();
        verify(plugins).disablePlugin(broken);
        broken.onDisable();
    }

    @Test
    void nobodyIsAlertedInAWorldThatIsIgnoredNow() throws Exception {
        World world = mock(World.class);
        when(world.getName()).thenReturn("lobby");
        when(world.getUID()).thenReturn(region.world());
        Player player = mock(Player.class);
        when(player.getLocation()).thenReturn(new Location(world, 190, 64, 320));
        when(world.getPlayers()).thenReturn(List.of(player));
        when(server.getWorld(region.world())).thenReturn(world);
        EcosystemPlugin plugin = start();
        EcosystemService.RegionCrossing recovered = new EcosystemService.RegionCrossing(
                region, ResourceKind.FISH, Status.STRAINED, Status.HEALTHY);
        plugin.notifyCrossing(recovered, null);
        assertEquals(1, core.published().size());

        config("global: {ignored-worlds: [lobby]}");
        plugin.reloadSettings();
        plugin.notifyCrossing(recovered, null);
        assertEquals(1, core.published().size());
        plugin.onDisable();
    }

    @Test
    void worldsLoadedLaterGetSpawnReserves() {
        when(server.getSpawnRadius()).thenReturn(16);
        EcosystemPlugin plugin = start();
        assertFalse(plugin.conservation().isReserve(region));
        World world = mock(World.class);
        when(world.getName()).thenReturn("late");
        when(world.getUID()).thenReturn(region.world());
        when(world.getSpawnLocation()).thenReturn(new Location(world, 190, 64, 320));
        when(server.getWorlds()).thenReturn(List.of(world));
        new dev.example.ecosystem.listener.SpawnListener(plugin).onWorldLoad(null);
        assertTrue(plugin.conservation().isReserve(region));
        assertTrue(plugin.conservation().blocksRegrowth(region));
        plugin.onDisable();
    }
}
