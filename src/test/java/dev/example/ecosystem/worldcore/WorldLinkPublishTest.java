package dev.example.ecosystem.worldcore;

import dev.example.ecosystem.domain.PlayerSettings;
import dev.example.ecosystem.domain.RegionArea;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.world.FakeWorld;
import dev.example.worldcore.api.ApiVersion;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Condition;
import dev.example.worldcore.api.EntryFragment;
import dev.example.worldcore.api.HistoryEvent;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Namespace;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.WorldCore;
import dev.example.worldcore.api.actionbar.ActionBar;
import dev.example.worldcore.testing.FakeWorldCore;
import dev.example.worldcore.testing.RecordingActionBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.GameMode;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Publishing, history, the entry line and messages through a real WorldLink on a fake WorldCore. */
class WorldLinkPublishTest {

    private static final int KINDS = ResourceKind.values().length;
    private static final Key RESERVE = new Key("ecosystem", "reserve");
    private static final Key OBJECTIVE = new Key("ecosystem", "objective");

    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());
    private final FakeWorldCore core = new FakeWorldCore();
    private final Server server = fake.plugin.getServer();
    private final ServicesManager services = mock(ServicesManager.class);
    private final Logger logger = mock(Logger.class);
    private final Player player = fake.player(GameMode.SURVIVAL);
    private final UUID playerId = UUID.randomUUID();
    private final PersistentDataContainer data = mock(PersistentDataContainer.class);
    private final UUID world = fake.world.getUID();
    private Region ashen;
    private Region birch;
    private Region cedar;
    private WorldLink link;

    @BeforeEach
    void setUp() {
        when(fake.plugin.getName()).thenReturn("Ecosystem");
        when(fake.plugin.getLogger()).thenReturn(logger);
        when(server.getServicesManager()).thenReturn(services);
        when(services.load(WorldCore.class)).thenReturn(core);
        doReturn(List.of(fake.world)).when(server).getWorlds();
        doReturn(fake.world).when(server).getWorld(world);
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.hasPermission("ecosystem.status")).thenReturn(true);
        when(player.getPersistentDataContainer()).thenReturn(data);
        doReturn(player).when(server).getPlayer(playerId);
        ashen = put("Ashen Downs", 0, 0, 255, 127);
        birch = put("Birch Hollow", 256, 0, 511, 127);
        cedar = put("Cedar Fen", -128, 0, -1, 127);
        link = connect();
    }

    private Region put(String name, int minX, int minZ, int maxX, int maxZ) {
        Region region = region(name, minX, minZ, maxX, maxZ, false);
        core.putRegion(region);
        return region;
    }

    private Region region(String name, int minX, int minZ, int maxX, int maxZ, boolean overlay) {
        return new Region(UUID.randomUUID(), world, overlay, name, new Key("worldcore", "forest"),
                "worldcore", new Box(minX, 0, minZ, maxX, 255, maxZ), 0, 0L);
    }

    @Test
    void theBiomeIsAlwaysTheTypeOfTheRegion() {
        assertEquals(Optional.of(BiomeGroup.FOREST), link.biome(cell(0, 0)));
        core.putRegion(new Region(ashen.id(), world, false, ashen.name(), BiomeGroup.DESERT.type(), ashen.owner(),
                ashen.bounds(), 0, 0L));
        assertEquals(Optional.of(BiomeGroup.DESERT), link.biome(cell(0, 0)), "after a retype");
        assertEquals(Optional.empty(), link.biome(cell(50, 50)), "no region there yet");
    }

    private WorldLink connect() {
        WorldLink result = WorldLink.connect(fake.plugin);
        result.attach(fake.plugin);
        return result;
    }

    private static RegionKey cell(UUID world, int rx, int rz) {
        return new RegionKey(world, rx, rz);
    }

    private RegionKey cell(int rx, int rz) {
        return cell(world, rx, rz);
    }

    private double health(Region region) {
        return core.property(region.id(), WorldLink.HEALTH).orElseThrow().value();
    }

    private String condition(Region region, Key key) {
        return core.conditions(region.id()).stream()
                .filter(c -> c.key().equals(key)).map(Condition::value).findFirst().orElse(null);
    }

    private EntryFragment status() {
        return core.fragments().get(WorldLink.STATUS);
    }

    private Component line(Region region) {
        return status().describe(playerId, region);
    }

    /** Ashen Downs with fish at 0.4 in both cells: strained. */
    private void strainedAshen(long now) {
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 0.4, now);
        fake.service.setFraction(cell(1, 0), ResourceKind.FISH, 0.4, now);
    }

    @Test
    void reconnectingRepublishesWhatChangedWhileItWasAway() {
        long now = System.currentTimeMillis();
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 0.0, now);
        link.publishAll(now);
        double before = health(ashen);
        fake.conservation.setReserve(cell(1, 0), true);
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 1.0, now);

        WorldLink again = connect();
        again.publishAll(now);

        assertTrue(health(ashen) > before);
        assertEquals("1/2 cells", condition(ashen, RESERVE));
    }

    // ---------------------------------------------------------------- health

    @Test
    void healthIsTheMeanOverCellsAndResourcesWithUntrackedCellsCountingAsFull() {
        long now = System.currentTimeMillis();
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 0.0, now);
        link.publishHealth(cell(0, 0), now);
        assertEquals((2.0 * KINDS - 1) / (2.0 * KINDS), health(ashen), 1e-9);
    }

    @Test
    void healthIsSetBackToOneAfterRecovery() {
        long now = System.currentTimeMillis();
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 0.0, now);
        link.publishHealth(cell(0, 0), now);
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 1.0, now);
        link.publishHealth(cell(0, 0), now);
        assertEquals(1.0, health(ashen), 1e-9);
    }

    @Test
    void regionsWithNoTrackedCellsAndNoHealthAreLeftAlone() {
        link.publishAll(System.currentTimeMillis());
        assertTrue(core.property(birch.id(), WorldLink.HEALTH).isEmpty());
    }

    @Test
    void healthIsClearedWhenNoResourceIsEnabled() {
        long now = System.currentTimeMillis();
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 0.0, now);
        link.publishAll(now);
        assertTrue(core.property(ashen.id(), WorldLink.HEALTH).isPresent());
        fake.configureResources(Map.of());
        link.publishAll(now);
        assertTrue(core.property(ashen.id(), WorldLink.HEALTH).isEmpty());
    }

    // ----------------------------------------------------------- conditions

    @Test
    void manualAndAutomaticReservesAreCountedPerRegion() {
        long now = System.currentTimeMillis();
        fake.conservation.setReserve(cell(0, 0), true);
        fake.conservation.setAutoReserves(List.of(new RegionArea(world, 3, 3, 0, 0)));
        link.publishConservation(now);
        assertEquals("1/2 cells", condition(ashen, RESERVE));
        assertEquals("1/2 cells", condition(birch, RESERVE));
        assertNull(condition(cedar, RESERVE));
    }

    @Test
    @Timeout(5)
    void aHugeRegionAreaFinishesQuickly() {
        fake.conservation.setAutoReserves(List.of(new RegionArea(world,
                -1_000_000_000, 1_000_000_000, -1_000_000_000, 1_000_000_000)));
        link.publishConservation(System.currentTimeMillis());
        assertEquals("2/2 cells", condition(ashen, RESERVE));
        assertEquals("2/2 cells", condition(birch, RESERVE));
    }

    @Test
    void reserveConditionsGoWhenTheReserveIsRemoved() {
        long now = System.currentTimeMillis();
        fake.conservation.setReserve(cell(0, 0), true);
        link.publishConservation(now);
        assertEquals("1/2 cells", condition(ashen, RESERVE));
        fake.conservation.setReserve(cell(0, 0), false);
        link.publishConservation(now);
        assertNull(condition(ashen, RESERVE));
    }

    @Test
    void objectivesAreMeanTargetsPerKindInDeclarationOrder() {
        long now = System.currentTimeMillis();
        fake.conservation.setObjective(cell(0, 0), ResourceKind.FOREST, 0.6);
        fake.conservation.setObjective(cell(1, 0), ResourceKind.FOREST, 0.8);
        fake.conservation.setObjective(cell(1, 0), ResourceKind.FISH, 0.5);
        link.publishConservation(now);
        assertEquals("fish 50%, forest 70%", condition(ashen, OBJECTIVE));
        assertNull(condition(birch, OBJECTIVE));
    }

    // -------------------------------------------------------------- history

    @Test
    void depletionAndRecoveryAreRecordedOnTheBaseRegionWhateverAlertsSay() throws Exception {
        long now = System.currentTimeMillis();
        link.recordCrossing(new EcosystemService.RegionCrossing(
                cell(0, 0), ResourceKind.FISH, Status.STRAINED, Status.DEPLETED), now);
        link.recordCrossing(new EcosystemService.RegionCrossing(
                cell(1, 0), ResourceKind.FISH, Status.DEPLETED, Status.HEALTHY), now + 1);
        List<HistoryEvent> events = core.history(ashen.id(), 10).get();
        assertEquals(2, events.size());
        // Newest first.
        assertEquals(new Key("ecosystem", "resource_recovered"), events.get(0).type());
        assertEquals(new Key("ecosystem", "resource_depleted"), events.get(1).type());
        assertEquals("Fish", events.get(1).detail());
        assertEquals(0, core.history(birch.id(), 10).get().size());
    }

    @Test
    void strainedIsNotRecordedAndCellsOutsideRegionsAreIgnored() throws Exception {
        long now = System.currentTimeMillis();
        link.recordCrossing(new EcosystemService.RegionCrossing(
                cell(0, 0), ResourceKind.FISH, Status.HEALTHY, Status.STRAINED), now);
        link.recordCrossing(new EcosystemService.RegionCrossing(
                cell(40, 40), ResourceKind.FISH, Status.STRAINED, Status.DEPLETED), now);
        assertEquals(0, core.history(ashen.id(), 10).get().size());
    }

    // ------------------------------------------------------------ entry line

    @Test
    void theEntryLineShowsTheWorstResourceInItsOwnColours() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        assertEquals(Component.text("Fish strained", NamedTextColor.YELLOW), line(ashen));
        fake.service.setFraction(cell(0, 0), ResourceKind.FOREST, 0.4, now);
        fake.service.setFraction(cell(1, 0), ResourceKind.FOREST, 0.4, now);
        fake.service.setFraction(cell(0, 0), ResourceKind.FISH, 0.0, now);
        fake.service.setFraction(cell(1, 0), ResourceKind.FISH, 0.0, now);
        assertEquals(Component.text("Fish depleted", NamedTextColor.RED), line(ashen));
    }

    @Test
    void theEntryLineIsNullWhenEverythingIsHealthy() {
        assertNull(line(ashen));
    }

    @Test
    void theEntryLineIsNullForOverlays() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        assertNull(status().describe(playerId, region("Overlay", 0, 0, 255, 127, true)));
    }

    @Test
    void theEntryLineIsNullForAnOfflinePlayer() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        doReturn(null).when(server).getPlayer(playerId);
        assertNull(line(ashen));
    }

    @Test
    void theEntryLineIsNullWithoutPermission() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        when(player.hasPermission("ecosystem.status")).thenReturn(false);
        assertNull(line(ashen));
    }

    @Test
    void theEntryLineIgnoresTheOldPlayerFlagWhichWorldCoreNowOwns() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        when(data.has(any(NamespacedKey.class))).thenReturn(true);
        assertNotNull(line(ashen));
    }

    @Test
    void theEntryLineIsNullWhenNoticesAreOffInTheConfig() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        when(fake.plugin.playerSettings()).thenReturn(new PlayerSettings(true, false));
        assertNull(line(ashen));
    }

    @Test
    void theEntryLineIsNullInAnIgnoredWorld() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        fake.configureIgnoredWorlds(Set.of(fake.world.getName()));
        assertNull(line(ashen));
    }

    @Test
    void theEntryLineIsNullInAnIgnoredGameMode() {
        long now = System.currentTimeMillis();
        strainedAshen(now);
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        assertNull(line(ashen));
    }

    // ---------------------------------------------------------- messages

    @Test
    void messagesGoToTheActionBarUnderTheEcosystemKey() {
        Component text = Component.text("Soil health: 80%");
        link.showMessage(player, "soil_health", text);
        RecordingActionBar bar = core.actionBar();
        assertEquals(List.of(new RecordingActionBar.Shown(
                new Key("ecosystem", "soil_health"), playerId, text, ActionBar.NORMAL)), bar.shown());
    }

    // ------------------------------------------------------------ failures

    @Test
    void aWorldCoreFailureDoesNotEscapeAndIsLoggedOncePerOperation() {
        WorldCore broken = mock(WorldCore.class);
        Namespace namespace = mock(Namespace.class);
        when(broken.apiVersion()).thenReturn(ApiVersion.CURRENT);
        when(broken.claim(fake.plugin)).thenReturn(namespace);
        when(broken.baseRegions(any())).thenThrow(new IllegalStateException("boom"));
        when(broken.actionBar()).thenThrow(new IllegalStateException("boom"));
        when(services.load(WorldCore.class)).thenReturn(broken);
        WorldLink brokenLink = WorldLink.connect(fake.plugin);
        brokenLink.attach(fake.plugin);
        fake.conservation.setReserve(cell(0, 0), true);
        long now = System.currentTimeMillis();
        for (int attempt = 0; attempt < 3; attempt++) {
            assertDoesNotThrow(() -> brokenLink.publishAll(now));
            assertDoesNotThrow(() -> brokenLink.publishConservation(now));
            assertDoesNotThrow(() -> brokenLink.showMessage(player, "soil_health", Component.text("x")));
        }
        // Health, conditions and the message: three kinds of failure, however often they repeat.
        verify(logger, times(3)).log(eq(Level.WARNING), anyString(), any(Throwable.class));
    }
}
