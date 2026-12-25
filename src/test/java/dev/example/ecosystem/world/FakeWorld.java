package dev.example.ecosystem.world;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.PlayerSettings;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.ConservationService;
import dev.example.ecosystem.service.ContributionService;
import dev.example.ecosystem.service.DailyLimitService;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.service.GroundService;
import dev.example.ecosystem.service.HelperService;
import dev.example.ecosystem.service.OreService;
import dev.example.ecosystem.worldcore.WorldLink;
import dev.example.worldcore.testing.FakeAttackers;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.BoundingBox;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A flat grass world (ground at y=64) with only region (0, 0) loaded. */
public final class FakeWorld {

    public static final int GROUND = 64;
    private static final int SIZE = 128;

    private static final Set<Material> SOLID = Set.of(Material.GRASS_BLOCK, Material.DIRT,
            Material.COARSE_DIRT, Material.FARMLAND, Material.WATER, Material.OAK_FENCE);

    public record Pos(int x, int y, int z) {
    }

    final Map<Pos, Material> blocks = new HashMap<>();
    final UUID id = UUID.randomUUID();
    public final RegionKey region = new RegionKey(id, 0, 0);
    public final EcosystemPlugin plugin = mock(EcosystemPlugin.class);
    public final FakeAttackers attackers = new FakeAttackers();
    public final EcosystemService service;
    public final ConservationService conservation = new ConservationService();
    /** Crop positions count as ripe unless listed here. */
    public final Set<Pos> unripe = new HashSet<>();
    public final List<Player> players = new ArrayList<>();
    public final List<EntityType> spawned = new ArrayList<>();
    public final OreService ores = new OreService(new OreSettings(false, false, false,
            OreSettings.Placement.RANDOM, 60, 8, Map.of()), 8);
    final GroundService ground = new GroundService(8);
    public final ContributionService contributions = new ContributionService();
    public final HelperService helpers = new HelperService();
    final DailyLimitService dailyLimits = new DailyLimitService();
    final Set<ChunkRef> unloaded = new HashSet<>();
    /** Blocks somebody is standing in. */
    public final Set<Pos> occupied = new HashSet<>();
    public final World world;

    public FakeWorld(WorldEffects effects) {
        this(effects, true);
    }

    public FakeWorld(WorldEffects effects, boolean scarcity) {
        WorldLink link = mock(WorldLink.class);
        when(link.attackers()).thenReturn(attackers);
        when(plugin.worldLink()).thenReturn(link);
        installServer();
        EcosystemSettings base = EcosystemSettings.defaults();
        Map<ResourceKind, ResourceParams> params = new EnumMap<>(ResourceKind.class);
        for (ResourceKind kind : ResourceKind.values()) {
            params.put(kind, new ResourceParams(1500, 0, 1, 0.05, 0.5, 0.15, 1));
        }
        service = new EcosystemService(new EcosystemSettings(8, Set.of(), Set.of("CREATIVE"), 30, 50, 1, 30,
                12, 60, 7, 24, 0.02, 30, scarcity, 0.3, "x", Set.of(ResourceKind.values()), false, Set.of(), params));
        world = proxy(World.class, (self, method, args) -> switch (method.getName()) {
            case "getUID" -> id;
            case "getName" -> "fake";
            case "getPlayers" -> players;
            case "spawnEntity" -> {
                spawned.add((EntityType) args[1]);
                Entity entity = mock(Entity.class);
                when(entity.isValid()).thenReturn(true);
                yield entity;
            }
            case "spawnParticle" -> null;
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getNearbyEntities" -> {
                BoundingBox box = (BoundingBox) args[0];
                yield occupied.contains(new Pos((int) box.getMinX(), (int) box.getMinY(),
                        (int) box.getMinZ())) ? List.of(mock(Player.class)) : List.of();
            }
            case "getNearbyEntitiesByType", "getNearbyPlayers" -> List.of();
            case "equals" -> self == args[0];
            case "hashCode" -> System.identityHashCode(self);
            case "isChunkLoaded" -> loaded((int) args[0], (int) args[1]);
            case "getLoadedChunks" -> {
                List<Chunk> all = new ArrayList<>();
                for (int cx = 0; cx < SIZE / 16; cx++) {
                    for (int cz = 0; cz < SIZE / 16; cz++) {
                        if (loaded(cx, cz)) {
                            all.add(chunk(cx, cz));
                        }
                    }
                }
                yield all.toArray(Chunk[]::new);
            }
            case "getChunkAt" -> chunk((int) args[0], (int) args[1]);
            case "getBlockAt" -> block((int) args[0], (int) args[1], (int) args[2]);
            case "getHighestBlockAt" -> block((int) args[0],
                    highest((int) args[0], (int) args[1]), (int) args[1]);
            default -> throw new UnsupportedOperationException(method.toString());
        });
        Server server = Bukkit.getServer();
        when(plugin.getServer()).thenReturn(server);
        when(plugin.service()).thenReturn(service);
        when(plugin.ores()).thenReturn(ores);
        when(plugin.ground()).thenReturn(ground);
        when(plugin.worldEffects()).thenReturn(effects);
        when(plugin.conservation()).thenReturn(conservation);
        when(plugin.contributions()).thenReturn(contributions);
        when(plugin.helpers()).thenReturn(helpers);
        when(plugin.dailyLimits()).thenReturn(dailyLimits);
        when(plugin.playerSettings()).thenReturn(new PlayerSettings(true, true));
        when(plugin.regionAt(any())).thenAnswer(call -> {
            Location at = call.getArgument(0);
            return RegionGrid.keyAt(id, at.getBlockX(), at.getBlockZ(), 8);
        });
        when(plugin.trackedWorld(region)).thenReturn(world);
        when(plugin.regrowthWorld(region)).thenReturn(world);
        when(server.getWorlds()).thenReturn(List.of(world));
        when(server.getWorld(id)).thenReturn(world);
    }

    public void set(int x, int y, int z, Material type) {
        blocks.put(new Pos(x, y, z), type);
    }

    public Material get(int x, int y, int z) {
        return blocks.getOrDefault(new Pos(x, y, z),
                y > GROUND ? Material.AIR : y == GROUND ? Material.GRASS_BLOCK : Material.DIRT);
    }

    List<Pos> find(Material type) {
        return blocks.entrySet().stream().filter(e -> e.getValue() == type)
                .map(Map.Entry::getKey).toList();
    }

    public double health(ResourceKind kind) {
        return service.fraction(region, kind, System.currentTimeMillis());
    }

    /** Replaces the fake service's settings with a copy that has these ignored worlds. */
    public void configureIgnoredWorlds(Set<String> ignoredWorlds) {
        EcosystemSettings s = service.settings();
        service.updateSettings(copy(s, ignoredWorlds, s.resources()));
    }

    /** Replaces the fake service's settings with a copy that has these resources. */
    public void configureResources(Map<ResourceKind, ResourceParams> resources) {
        EcosystemSettings s = service.settings();
        service.updateSettings(copy(s, s.ignoredWorlds(), resources));
    }

    /** Replaces the fake service's settings with a copy that has alerts on or off. */
    public void configureAlerts(boolean alerts) {
        EcosystemSettings s = service.settings();
        service.updateSettings(new EcosystemSettings(s.regionSizeChunks(), s.ignoredWorlds(),
                s.ignoredGameModes(), s.simTickIntervalSeconds(), s.regionsPerTick(), s.timeScale(),
                s.maxCatchupDays(), s.consumptionHalfLifeHours(), s.sampleIntervalMinutes(),
                s.retentionDays(), s.trendWindowHours(), s.trendThreshold(), s.flushIntervalSeconds(),
                s.scarcityEnabled(), s.scarcityThreshold(), s.scarcityMessage(), s.scarcityResources(),
                alerts, s.alertResources(), s.resources()));
    }

    private static EcosystemSettings copy(EcosystemSettings s, Set<String> ignoredWorlds,
                                          Map<ResourceKind, ResourceParams> resources) {
        return new EcosystemSettings(s.regionSizeChunks(), ignoredWorlds, s.ignoredGameModes(),
                s.simTickIntervalSeconds(), s.regionsPerTick(), s.timeScale(),
                s.maxCatchupDays(), s.consumptionHalfLifeHours(), s.sampleIntervalMinutes(),
                s.retentionDays(), s.trendWindowHours(), s.trendThreshold(), s.flushIntervalSeconds(),
                s.scarcityEnabled(), s.scarcityThreshold(), s.scarcityMessage(), s.scarcityResources(),
                s.alertsEnabled(), s.alertResources(), resources);
    }

    public Player player(GameMode mode) {
        Player player = mock(Player.class);
        when(player.getWorld()).thenReturn(world);
        when(player.getGameMode()).thenReturn(mode);
        when(player.getName()).thenReturn("Tester");
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(new Location(world, 5, 65, 5));
        return player;
    }

    private int highest(int x, int z) {
        int y = GROUND + 10;
        while (!SOLID.contains(get(x, y, z))) {
            y--;
        }
        return y;
    }

    private boolean loaded(int cx, int cz) {
        return cx >= 0 && cx < SIZE / 16 && cz >= 0 && cz < SIZE / 16
                && !unloaded.contains(new ChunkRef(id, cx, cz));
    }

    private Chunk chunk(int cx, int cz) {
        return proxy(Chunk.class, (self, method, args) -> switch (method.getName()) {
            case "getX" -> cx;
            case "getZ" -> cz;
            case "getWorld" -> world;
            case "getEntities" -> new Entity[0];
            case "getChunkSnapshot" -> snapshot(cx, cz);
            default -> throw new UnsupportedOperationException(method.toString());
        });
    }

    /** The chunk as it is now; later changes do not show. */
    private ChunkSnapshot snapshot(int cx, int cz) {
        Map<Pos, Material> copy = Map.copyOf(blocks);
        return proxy(ChunkSnapshot.class, (self, method, args) -> switch (method.getName()) {
            case "getBlockType" -> copy.getOrDefault(new Pos((cx << 4) + (int) args[0],
                    (int) args[1], (cz << 4) + (int) args[2]), Material.STONE);
            default -> throw new UnsupportedOperationException(method.toString());
        });
    }

    public Block block(int x, int y, int z) {
        if (!loaded(x >> 4, z >> 4)) {
            throw new AssertionError("would load the chunk at block " + x + ", " + z);
        }
        return proxy(Block.class, (self, method, args) -> switch (method.getName()) {
            case "getX" -> x;
            case "getY" -> y;
            case "getZ" -> z;
            case "getWorld" -> world;
            case "getType" -> get(x, y, z);
            case "getLocation" -> new Location(world, x, y, z);
            case "getChunk" -> chunk(x >> 4, z >> 4);
            case "isPassable" -> !SOLID.contains(get(x, y, z));
            case "getBlockData" -> {
                Ageable data = mock(Ageable.class);
                when(data.getMaximumAge()).thenReturn(7);
                when(data.getAge()).thenReturn(unripe.contains(new Pos(x, y, z)) ? 3 : 7);
                yield data;
            }
            case "setType" -> {
                set(x, y, z, (Material) args[0]);
                yield null;
            }
            case "getRelative" -> block(x + (int) args[0], y + (int) args[1], z + (int) args[2]);
            case "isEmpty" -> get(x, y, z) == Material.AIR;
            case "isSolid" -> SOLID.contains(get(x, y, z));
            case "getLightFromSky" -> (byte) 15;
            default -> throw new UnsupportedOperationException(method.toString());
        });
    }

    private static void installServer() {
        if (Bukkit.getServer() != null) {
            return;
        }
        Server server = mock(Server.class);
        when(server.getLogger()).thenReturn(java.util.logging.Logger.getLogger("fake"));
        PluginManager plugins = mock(PluginManager.class);
        when(server.getPluginManager()).thenReturn(plugins);
        when(server.getTag(any(), any(), any())).thenAnswer(call -> {
            String key = ((NamespacedKey) call.getArgument(1)).getKey();
            Predicate<Material> test = switch (key) {
                case "logs" -> m -> m.name().endsWith("_LOG");
                case "leaves" -> m -> m.name().endsWith("_LEAVES");
                case "saplings" -> m -> m.name().endsWith("_SAPLING");
                case "crops" -> m -> m == Material.WHEAT;
                case "fishes" -> m -> m == Material.COD;
                case "flowers" -> m -> m == Material.POPPY;
                default -> m -> false;
            };
            return proxy(Tag.class, (self, method, args) -> method.getName().equals("isTagged")
                    ? (Object) test.test((Material) args[0]) : null);
        });
        try {
            // Bukkit.setServer also logs a version that only a real server has.
            java.lang.reflect.Field field = Bukkit.class.getDeclaredField("server");
            field.setAccessible(true);
            field.set(null, server);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
