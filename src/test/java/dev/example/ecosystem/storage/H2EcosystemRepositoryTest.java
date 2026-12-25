package dev.example.ecosystem.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.Habitat;
import dev.example.ecosystem.domain.OreState;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceSample;
import dev.example.ecosystem.domain.ResourceState;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.StorageException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class H2EcosystemRepositoryTest {

    @TempDir
    Path dir;

    private final RegionKey key = new RegionKey(UUID.randomUUID(), -3, 7);

    private PendingWrites sampleWrites(double quantity, long ts) {
        return new PendingWrites(
                List.of(new StoredResource(key, ResourceKind.FISH,
                        new ResourceState(quantity, 2.5, 9.0, ts))),
                List.of(new StoredSample(key, ResourceKind.FISH,
                        new ResourceSample(ts, quantity, 200))),
                0);
    }

    @Test
    void roundTripsStateAndSamplesAcrossReopen() throws Exception {
        Path db = dir.resolve("ecosystem");
        try (H2EcosystemRepository repo = new H2EcosystemRepository(db)) {
            repo.write(sampleWrites(120, 1000));
        }
        try (H2EcosystemRepository repo = new H2EcosystemRepository(db)) {
            LoadedData data = repo.loadAll(0);
            assertEquals(1, data.states().size());
            StoredResource row = data.states().get(0);
            assertEquals(key, row.key());
            assertEquals(ResourceKind.FISH, row.kind());
            assertEquals(120.0, row.state().quantity());
            assertEquals(2.5, row.state().recentConsumption());
            assertEquals(9.0, row.state().totalConsumed());
            assertEquals(1000L, row.state().lastSimMillis());
            assertEquals(1, data.samples().size());
        }
    }

    @Test
    void writesAreUpsertsSoRetriesDoNotDuplicate() throws Exception {
        try (H2EcosystemRepository repo = new H2EcosystemRepository(dir.resolve("db"))) {
            repo.write(sampleWrites(100, 1000));
            repo.write(sampleWrites(100, 1000));
            repo.write(sampleWrites(80, 1000));
            LoadedData data = repo.loadAll(0);
            assertEquals(1, data.states().size());
            assertEquals(80.0, data.states().get(0).state().quantity());
            assertEquals(1, data.samples().size());
        }
    }

    @Test
    void pruningRemovesOnlyOldSamples() throws Exception {
        try (H2EcosystemRepository repo = new H2EcosystemRepository(dir.resolve("db"))) {
            repo.write(sampleWrites(100, 1000));
            repo.write(sampleWrites(90, 5000));
            repo.write(new PendingWrites(List.of(), List.of(), 3000));
            LoadedData data = repo.loadAll(0);
            assertEquals(1, data.samples().size());
            assertEquals(5000L, data.samples().get(0).sample().timestamp());
            assertEquals(1, data.states().size(), "states are never pruned");
        }
    }

    @Test
    void sampleCutoffFiltersOnLoadAndOrdersOldestFirst() throws Exception {
        try (H2EcosystemRepository repo = new H2EcosystemRepository(dir.resolve("db"))) {
            repo.write(sampleWrites(100, 3000));
            repo.write(sampleWrites(90, 1000));
            repo.write(sampleWrites(80, 2000));
            List<StoredSample> samples = repo.loadAll(1500).samples();
            assertEquals(2, samples.size());
            assertEquals(2000L, samples.get(0).sample().timestamp());
            assertEquals(3000L, samples.get(1).sample().timestamp());
        }
    }


    @Test
    void unknownResourceRowsAreIgnoredOnLoad() throws Exception {
        Path db = dir.resolve("unknown");
        String url = "jdbc:h2:file:" + db.toAbsolutePath();
        try (H2EcosystemRepository repo = new H2EcosystemRepository(db)) {
            try (Connection raw = new org.h2.Driver().connect(url, new java.util.Properties());
                 Statement st = raw.createStatement()) {
                st.execute("INSERT INTO region_resource VALUES ('" + UUID.randomUUID()
                        + "', 0, 0, 'diamonds', 1, 0, 0, 0)");
            }
            assertEquals(0, repo.loadAll(0).states().size());
        }
    }



    /** Upgrades a database one version old that holds a row in every kind of table. */
    @Test
    void everythingSurvivesARestart() throws Exception {
        Path db = dir.resolve("ecosystem");
        ExtraData old = ExtraData.empty();
        UUID player = UUID.randomUUID();
        BlockPos pos = new BlockPos(key.world(), 1, 64, 2);
        old.ores().add(new ExtraData.Ore(key, OreType.IRON, new OreState(9, 4, 1, 2, 5)));
        old.chunks().add(new ChunkRef(key.world(), -3, 4));
        old.placed().add(new ExtraData.Placed(pos, true));
        old.minedSpots().add(new ExtraData.MinedSpot(pos, OreType.DIAMOND, "DEEPSLATE", true));
        old.habitats().add(new ExtraData.HabitatRow(key, new Habitat(BiomeGroup.RIVER, 0.5)));
        old.reserves().add(new ExtraData.Reserve(key, true));
        old.objectives().add(new ExtraData.Objective(key, ResourceKind.SOIL, 0.5, true, 77, true));
        old.bareGround().add(new ExtraData.BareGround(pos, true));
        old.contributions().add(new ExtraData.PlayerTotal(
                player, ResourceKind.FISH, new Contribution(4, 2.5)));
        old.saplings().add(new ExtraData.Sapling(pos, player));
        old.goalHelp().add(new ExtraData.GoalHelp(key, ResourceKind.FISH, player, 2.5));
        old.owedRewards().add(new ExtraData.OwedReward(player, ResourceKind.SOIL, 2));
        try (H2EcosystemRepository repo = new H2EcosystemRepository(db)) {
            repo.pinRegionSize(8);
            PendingWrites state = sampleWrites(120, 1000);
            repo.write(new PendingWrites(state.states(), state.samples(), 0, old));
        }
        try (H2EcosystemRepository repo = new H2EcosystemRepository(db)) {
            assertEquals(sampleWrites(120, 1000).states(), repo.loadAll(0).states());
            assertEquals(sampleWrites(120, 1000).samples(), repo.loadAll(0).samples());
            assertEquals(old, repo.loadExtra());
            assertEquals(8, repo.pinRegionSize(16));

            ExtraData added = ExtraData.empty();
            added.dailyLimits().add(new ExtraData.DailyLimit(key, ResourceKind.FOREST, 1000, 3));
            repo.write(new PendingWrites(List.of(), List.of(), 0, added));
            assertEquals(added.dailyLimits(), repo.loadExtra().dailyLimits());
        }
    }

    /** A batch that fails part-way must leave nothing behind, not the rows written before the error. */
    @Test
    void failedBatchIsNotPartlyCommitted() throws Exception {
        H2EcosystemRepository repo = new H2EcosystemRepository(dir.resolve("partial"));
        try {
            RegionKey key = new RegionKey(UUID.randomUUID(), 0, 0);
            ExtraData extra = ExtraData.empty();
            // A habitat without a biome makes the batch fail after the state rows were written.
            extra.habitats().add(new ExtraData.HabitatRow(key, new Habitat(null, 1.0)));
            PendingWrites batch = new PendingWrites(
                    List.of(new StoredResource(key, ResourceKind.FISH,
                            new ResourceState(10.0, 0.0, 0.0, 1L))),
                    List.of(), 0L, extra);

            assertThrows(StorageException.class, () -> repo.write(batch));

            assertTrue(repo.loadAll(0L).states().isEmpty(),
                    "rows from a failed batch must not survive the rollback");
        } finally {
            repo.close();
        }
    }
}
