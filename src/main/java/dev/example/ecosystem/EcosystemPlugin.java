package dev.example.ecosystem;

import dev.example.ecosystem.command.EcosystemCommand;
import dev.example.ecosystem.config.PluginConfig;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.Habitat;
import dev.example.ecosystem.domain.ObjectiveRewards;
import dev.example.ecosystem.domain.PlayerSettings;
import dev.example.ecosystem.domain.ResourceText;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.listener.NatureListener;
import dev.example.ecosystem.listener.OreListener;
import dev.example.ecosystem.listener.ReserveListener;
import dev.example.ecosystem.listener.RestorationListener;
import dev.example.ecosystem.listener.SpawnListener;
import dev.example.ecosystem.service.ConservationService;
import dev.example.ecosystem.service.ContributionService;
import dev.example.ecosystem.service.DailyLimitService;
import dev.example.ecosystem.service.GroundService;
import dev.example.ecosystem.service.HelperService;
import dev.example.ecosystem.service.OreService;
import dev.example.ecosystem.storage.ExtraData;
import dev.example.ecosystem.world.CropPlacer;
import dev.example.ecosystem.world.ForestPlacer;
import dev.example.ecosystem.world.GroundCoverPlacer;
import dev.example.ecosystem.world.HabitatSurveyor;
import dev.example.ecosystem.world.HerdPlacer;
import dev.example.ecosystem.world.ObjectiveTask;
import dev.example.ecosystem.world.OrePlacer;
import dev.example.ecosystem.domain.RegionArea;
import dev.example.ecosystem.domain.RegionGrid;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.listener.FishingListener;
import dev.example.ecosystem.listener.ForestListener;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.storage.EcosystemRepository;
import dev.example.ecosystem.storage.H2EcosystemRepository;
import dev.example.ecosystem.storage.LoadedData;
import dev.example.ecosystem.worldcore.WorldLink;
import dev.example.ecosystem.storage.PendingWrites;
import dev.example.ecosystem.storage.StorageWriter;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.ConfigException;
import dev.example.worldcore.api.ConfigFile;
import dev.example.worldcore.api.Notice;
import dev.example.worldcore.api.StorageException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Simulates regional natural resources and limits ore regeneration.
 *
 * <p>Wiring only: config, storage, service, listeners, command, scheduled
 * tasks and shutdown. Decision logic lives in {@code domain}.
 */
public final class EcosystemPlugin extends JavaPlugin {

    private EcosystemService service;
    private EcosystemRepository repository;
    private StorageWriter writer;
    private BukkitTask simulationTask;
    private BukkitTask flushTask;
    private OreService ores;
    private ConservationService conservation;
    private GroundService ground;
    private WorldEffects worldEffects;
    private ObjectiveRewards objectiveRewards;
    private PlayerSettings playerSettings;
    private boolean sidebar;
    private ContributionService contributions;
    private HelperService helpers;
    private DailyLimitService dailyLimits;
    private WorldLink worldLink;

    @Override
    public void onEnable() {
        try {
            worldLink = WorldLink.connect(this);
        } catch (IllegalStateException e) {
            getLogger().severe(e.getMessage() + " Disabling " + getName() + ".");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        PluginConfig config;
        try {
            ConfigFile.Loaded<PluginConfig> loaded = PluginConfig.load(this);
            loaded.warnings().forEach(warning -> getLogger().warning("config.yml: " + warning));
            config = loaded.settings();
        } catch (ConfigException e) {
            e.errors().forEach(error -> getLogger().severe("config.yml: " + error));
            getLogger().severe("Fix config.yml and restart. Ecosystem is disabled.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        EcosystemSettings settings = config.settings();
        worldEffects = config.worldEffects();
        objectiveRewards = config.objectiveRewards();
        playerSettings = config.players();
        sidebar = config.sidebar();

        try {
            Path folder = getDataFolder().toPath().resolve("data");
            Files.createDirectories(folder);
            repository = new H2EcosystemRepository(folder.resolve("ecosystem"));
            int regionSize = repository.pinRegionSize(settings.regionSizeChunks());
            if (regionSize != settings.regionSizeChunks()) {
                getLogger().severe("global.region.size-chunks is " + settings.regionSizeChunks()
                        + " but the stored data was made with " + regionSize + ", which stays in use. "
                        + "To really change it, stop the server and delete " + folder
                        + "; all Ecosystem data is then lost.");
                settings = settings.withRegionSizeChunks(regionSize);
            }

            // Blocking reads are acceptable here: this runs once, before the
            // simulation or any listener can touch the main thread.
            LoadedData loaded = repository.loadAll(
                    System.currentTimeMillis() - settings.retentionMillis());
            service = new EcosystemService(settings);
            service.updateEnvironment(config.environment());
            service.restore(loaded);
            ExtraData extra = repository.loadExtra();
            service.restoreHabitats(extra.habitats());
            ores = new OreService(config.ore(), settings.regionSizeChunks());
            ores.restore(extra);
            conservation = new ConservationService();
            conservation.restore(extra);
            ground = new GroundService(settings.regionSizeChunks());
            ground.restore(extra);
            contributions = new ContributionService();
            contributions.restore(extra);
            helpers = new HelperService();
            helpers.restore(extra);
            dailyLimits = new DailyLimitService();
            dailyLimits.restore(extra, System.currentTimeMillis());
            updateSpawnReserves();
            getLogger().info("Loaded " + service.regionCount() + " tracked regions.");
        } catch (StorageException | IOException e) {
            getLogger().severe("Could not start storage: " + e.getMessage());
            getLogger().log(Level.SEVERE, "Storage error", e);
            if (repository != null) {
                repository.close();
                repository = null;
            }
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        writer = new StorageWriter(repository, getLogger());
        worldLink.includeInBackup(this, file -> {
            CompletableFuture<Void> done = new CompletableFuture<>();
            backUp(file, done);
            return done;
        });

        worldLink.attach(this);
        followBiomes();
        worldLink.publishAll(System.currentTimeMillis());
        getServer().getPluginManager().registerEvents(new FishingListener(this), this);
        getServer().getPluginManager().registerEvents(new ForestListener(this), this);

        getServer().getPluginManager().registerEvents(new NatureListener(this), this);
        getServer().getPluginManager().registerEvents(new RestorationListener(this), this);
        getServer().getPluginManager().registerEvents(new ReserveListener(this), this);
        getServer().getPluginManager().registerEvents(new OreListener(this), this);
        getServer().getPluginManager().registerEvents(new SpawnListener(this), this);
        getServer().getScheduler().runTaskTimer(this, () -> worldLink.refreshSidebars(sidebar), 20L, 40L);
        getServer().getScheduler().runTaskTimer(this, new OrePlacer(this), 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, new ForestPlacer(this), 20L, 200L);
        getServer().getScheduler().runTaskTimer(this, new CropPlacer(this), 60L, 200L);
        getServer().getScheduler().runTaskTimer(this, new GroundCoverPlacer(this), 100L, 200L);
        getServer().getScheduler().runTaskTimer(this, new HerdPlacer(this), 140L, 1200L);
        getServer().getScheduler().runTaskTimer(this, new ObjectiveTask(this), 180L, 200L);
        getServer().getScheduler().runTaskTimer(this,
                () -> worldLink.publishAll(System.currentTimeMillis()), 6000L, 6000L);

        PluginCommand command = getCommand("ecosystem");
        if (command != null) {
            EcosystemCommand handler = new EcosystemCommand(this);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }

        long simPeriod = settings.simTickIntervalSeconds() * 20L;
        simulationTask = getServer().getScheduler().runTaskTimer(this,
                this::simulationTick, simPeriod, simPeriod);

        long flushPeriod = settings.flushIntervalSeconds() * 20L;
        flushTask = getServer().getScheduler().runTaskTimer(this, this::flush,
                flushPeriod, flushPeriod);

        getLogger().info("Ecosystem enabled. Tracking "
                + settings.resources().size()
                + " resource type(s) in " + settings.regionSizeChunks() + "-chunk regions.");
    }

    @Override
    public void onDisable() {
        if (simulationTask != null) {
            simulationTask.cancel();
        }
        if (flushTask != null) {
            flushTask.cancel();
        }
        if (writer != null) {
            writer.shutdown(); // lets an in-flight batch finish
        }
        if (service != null && repository != null) {
            try {
                for (PendingWrites failed : writer.takeFailed()) {
                    requeue(failed);
                }
                PendingWrites last = drain();
                if (!last.isEmpty()) {
                    repository.write(last);
                }
            } catch (StorageException e) {
                getLogger().log(Level.SEVERE,
                        "Final save failed; recent ecosystem changes were lost", e);
            }
        }
        if (repository != null) {
            repository.close();
        }
    }

    private void simulationTick() {
        followBiomes();
        EcosystemService.TickResult result = service.tick(
                System.currentTimeMillis(), service.settings().regionsPerTick());
        for (EcosystemService.RegionCrossing crossing : result.crossings()) {
            notifyCrossing(crossing, null);
        }
    }

    /**
     * Notifies players of a resource's health crossing a status threshold
     * (section 2.J). If {@code cause} is known (a harvest triggered it), only
     * that player is told, tying the cause to the effect directly. Otherwise
     * (background regeneration recovering a region) every player currently
     * standing in the region is told, since no single action caused it.
     */
    public void notifyCrossing(EcosystemService.RegionCrossing crossing, Player cause) {
        if (crossing == null) {
            return;
        }
        long now = System.currentTimeMillis();
        worldLink().recordCrossing(crossing, now);
        worldLink().publishHealth(crossing.region(), now);
        if (!service.settings().alertsEnabled(crossing.kind())) {
            return;
        }
        boolean worse = crossing.to().ordinal() > crossing.from().ordinal();
        Component message = Component.text(
                ResourceText.alert(crossing.kind(), worse),
                worse ? NamedTextColor.RED : NamedTextColor.GREEN);
        if (cause != null) {
            worldLink().publish(Notice.news(List.of(cause)).chat(message));
            return;
        }
        World world = trackedWorld(crossing.region());
        if (world == null) {
            return;
        }
        worldLink().publish(Notice.news(world.getPlayers().stream()
                .filter(player -> regionAt(player.getLocation()).equals(crossing.region())).toList()).chat(message));
    }

    /**
     * Marks every region overlapping the vanilla spawn-protection radius
     * around each tracked world's spawn as reserved (section 2.K), derived
     * from the server's own setting rather than a separate Ecosystem one.
     */
    public void updateSpawnReserves() {
        int radius = getServer().getSpawnRadius();
        List<RegionArea> spawnReserves = new ArrayList<>();
        if (radius > 0) {
            int sizeChunks = service.settings().regionSizeChunks();
            for (World world : getServer().getWorlds()) {
                if (service.settings().isWorldIgnored(world.getName())) {
                    continue;
                }
                Location spawn = world.getSpawnLocation();
                spawnReserves.add(RegionGrid.areaAround(
                        world.getUID(), spawn.getBlockX(), spawn.getBlockZ(), radius, sizeChunks));
            }
        }
        conservation.setAutoReserves(spawnReserves);
    }

    /** Hands pending changes to the storage thread; never blocks the main thread. */
    private void flush() {
        if (writer.isBusy()) {
            return; // back-pressure: keep accumulating, send a bigger batch next time
        }
        PendingWrites writes = takeUnsaved();
        if (!writes.isEmpty()) {
            writer.submit(writes);
        }
    }

    private void backUp(Path file, CompletableFuture<Void> done) {
        if (writer.isBusy()) {
            getServer().getScheduler().runTask(this, () -> backUp(file, done));
        } else {
            writer.submit(takeUnsaved(), file, done);
        }
    }

    /**
     * Everything not saved yet, including what a write failed to save. Only while the writer is
     * idle: a batch failing after this would otherwise be requeued after newer changes were saved,
     * and overwrite them.
     */
    private PendingWrites takeUnsaved() {
        for (PendingWrites failed : writer.takeFailed()) {
            requeue(failed);
        }
        return drain();
    }

    private PendingWrites drain() {
        long now = System.currentTimeMillis();
        PendingWrites writes = service.drain(now);
        ores.drain(writes.extra());
        conservation.drain(writes.extra());
        ground.drain(writes.extra());
        contributions.drain(writes.extra());
        helpers.drain(writes.extra());
        dailyLimits.drain(writes.extra(), now);
        return writes;
    }

    private void requeue(PendingWrites failed) {
        service.requeue(failed);
        ores.requeue(failed.extra());
        conservation.requeue(failed.extra());
        ground.requeue(failed.extra());
        contributions.requeue(failed.extra());
        helpers.requeue(failed.extra());
        dailyLimits.requeue(failed.extra());
    }

    /** Surveys the region's habitat once, the first time something happens there. */
    public void survey(Location location) {
        RegionKey key = regionAt(location);
        if (service.needsHabitat(key)) {
            HabitatSurveyor.waterShare(location.getWorld(), key, service.settings().regionSizeChunks())
                    .ifPresent(water -> service.setHabitat(key,
                            new Habitat(worldLink.biome(key).orElse(BiomeGroup.OTHER), water)));
        }
    }

    /** Applies the biome WorldCore gives each surveyed region, which an administrator can change. */
    private void followBiomes() {
        for (RegionKey key : service.surveyedRegions()) {
            worldLink.biome(key).ifPresent(biome -> service.setBiome(key, biome));
        }
    }

    /** The world of a region, or null if it is not loaded or ignored. */
    public World trackedWorld(RegionKey region) {
        World world = getServer().getWorld(region.world());
        return world == null || service.settings().isWorldIgnored(world.getName()) ? null : world;
    }

    /**
     * The world of a region Ecosystem may physically regrow, or null if it is
     * not loaded, ignored, or only protected because it surrounds spawn.
     */
    public World regrowthWorld(RegionKey region) {
        return conservation.blocksRegrowth(region) ? null : trackedWorld(region);
    }

    public WorldEffects worldEffects() {
        return worldEffects;
    }

    public ObjectiveRewards objectiveRewards() {
        return objectiveRewards;
    }

    public PlayerSettings playerSettings() {
        return playerSettings;
    }

    public ContributionService contributions() {
        return contributions;
    }

    public HelperService helpers() {
        return helpers;
    }

    public DailyLimitService dailyLimits() {
        return dailyLimits;
    }

    public GroundService ground() {
        return ground;
    }

    public OreService ores() {
        return ores;
    }

    public ConservationService conservation() {
        return conservation;
    }

    /**
     * Reads config.yml again and applies it.
     *
     * @return what the admin should know
     * @throws ConfigException if the file can't be used; the previous settings then stay in use
     */
    public List<String> reloadSettings() throws ConfigException {
        ConfigFile.Loaded<PluginConfig> loaded = PluginConfig.load(this);
        PluginConfig config = loaded.settings();

        EcosystemSettings fresh = config.settings();
        EcosystemSettings old = service.settings();
        List<String> notes = new ArrayList<>(loaded.warnings());
        if (fresh.regionSizeChunks() != old.regionSizeChunks()) {
            fresh = fresh.withRegionSizeChunks(old.regionSizeChunks());
            notes.add("global.region.size-chunks cannot change once data is stored (still "
                    + old.regionSizeChunks() + ").");
        }
        if (fresh.simTickIntervalSeconds() != old.simTickIntervalSeconds()) {
            notes.add("global.simulation.tick-interval-seconds applies after a restart.");
        }
        if (fresh.flushIntervalSeconds() != old.flushIntervalSeconds()) {
            notes.add("global.storage.flush-interval-seconds applies after a restart.");
        }
        service.updateSettings(fresh);
        service.updateEnvironment(config.environment());
        ores.updateSettings(config.ore());
        worldEffects = config.worldEffects();
        objectiveRewards = config.objectiveRewards();
        playerSettings = config.players();
        sidebar = config.sidebar();
        updateSpawnReserves();
        worldLink().forgetRegions();
        worldLink().publishAll(System.currentTimeMillis());
        return notes;
    }

    /** Publishes reserves and objectives again after one changed. */
    public void conservationChanged() {
        worldLink().publishConservation(System.currentTimeMillis());
    }

    public EcosystemService service() {
        return service;
    }

    /** The link to WorldCore. Set by onEnable, which disables the plugin if it cannot connect. */
    public WorldLink worldLink() {
        return worldLink;
    }

    public RegionKey regionAt(Location location) {
        return RegionGrid.keyAt(
                location.getWorld().getUID(),
                location.getBlockX(),
                location.getBlockZ(),
                service.settings().regionSizeChunks());
    }
}
