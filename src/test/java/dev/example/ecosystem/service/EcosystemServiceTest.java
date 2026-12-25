package dev.example.ecosystem.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.EnvironmentSettings;
import dev.example.ecosystem.domain.Habitat;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.domain.Trend;
import dev.example.ecosystem.storage.LoadedData;
import dev.example.ecosystem.storage.PendingWrites;
import dev.example.worldcore.api.BiomeGroup;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EcosystemServiceTest {

    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    private final RegionKey key = new RegionKey(UUID.randomUUID(), 0, 0);
    private final EcosystemService service = new EcosystemService(EcosystemSettings.defaults());

    private ResourceView fish(long now) {
        return service.view(key, now).resources().stream()
                .filter(v -> v.kind() == ResourceKind.FISH).findFirst().orElseThrow();
    }

    @Test
    void pristineRegionIsFullAndUntrackedAndViewingDoesNotCreateIt() {
        ResourceView view = fish(0);
        assertFalse(view.tracked());
        assertEquals(1.0, view.fraction(), 1e-9);
        assertEquals(0, service.regionCount());
        assertTrue(service.drain(0).isEmpty());
    }

    @Test
    void harvestingLowersHealthAndMarksDataForSaving() {
        for (int i = 0; i < 100; i++) {
            service.recordHarvest(key, ResourceKind.FISH, 1, 0);
        }
        ResourceView view = fish(0);
        assertEquals(0.5, view.fraction(), 1e-9);
        assertEquals(100.0, view.totalConsumed(), 1e-9);
        assertTrue(view.tracked());

        PendingWrites writes = service.drain(0);
        assertEquals(1, writes.states().size());
        assertTrue(service.drain(0).isEmpty(), "drain clears the pending set");
    }

    @Test
    void aChangedBiomeChangesCapacityButNotHealth() {
        service.updateEnvironment(new EnvironmentSettings(true,
                Map.of(BiomeGroup.DESERT, Map.of(ResourceKind.FISH, 0.5)), 0.25, 0.2, List.of(),
                EnvironmentSettings.Neighbors.NONE));
        service.setBiome(key, BiomeGroup.DESERT);
        assertTrue(service.needsHabitat(key), "only surveyed regions follow");
        service.setHabitat(key, new Habitat(BiomeGroup.PLAINS, 0.25));
        service.recordHarvest(key, ResourceKind.FISH, 100, 0); // half of 200
        service.drain(0);

        service.setBiome(key, BiomeGroup.DESERT);

        assertEquals(new Habitat(BiomeGroup.DESERT, 0.25), service.habitat(key));
        assertEquals(0.5, fish(0).fraction(), 1e-9);
        PendingWrites writes = service.drain(0);
        assertEquals(1, writes.extra().habitats().size());
        assertEquals(50.0, writes.states().getFirst().state().quantity(), 1e-9);
        service.setBiome(key, BiomeGroup.DESERT);
        assertTrue(service.drain(0).isEmpty(), "an unchanged biome writes nothing");
    }

    @Test
    void depletedRegionRecoversOverTime() {
        for (int i = 0; i < 200; i++) {
            service.recordHarvest(key, ResourceKind.FISH, 1, 0);
        }
        assertEquals(Status.DEPLETED, fish(0).status());
        assertTrue(fish(20 * DAY).fraction() > 0.3);
    }

    @Test
    void viewIsReadOnly() {
        service.recordHarvest(key, ResourceKind.FISH, 50, 0);
        service.drain(0);
        fish(5 * DAY);
        assertTrue(service.drain(5 * DAY).isEmpty());
    }

    @Test
    void trendNeedsHistoryThenReportsDirection() {
        service.recordHarvest(key, ResourceKind.FISH, 120, 0); // 40% health: strained
        assertEquals(Trend.UNKNOWN, fish(HOUR).trend());
        // Regrowth after several hours with samples recorded hourly.
        for (int h = 1; h <= 30; h++) {
            service.tick(h * HOUR, 10);
        }
        assertEquals(Trend.RISING, fish(30 * HOUR).trend());
        assertTrue(fish(30 * HOUR).recovering());
    }

    @Test
    void tickIsBoundedAndRoundRobin() {
        for (int i = 0; i < 5; i++) {
            service.recordHarvest(new RegionKey(UUID.randomUUID(), i, 0), ResourceKind.FISH, 1, 0);
        }
        assertEquals(2, service.tick(HOUR, 2).regionsProcessed());
        assertEquals(5, service.tick(2 * HOUR, 99).regionsProcessed());
        assertEquals(0, new EcosystemService(EcosystemSettings.defaults()).tick(0, 10).regionsProcessed());
    }

    @Test
    void samplesAreRecordedOncePerIntervalAndPersisted() {
        service.recordHarvest(key, ResourceKind.FISH, 1, 0);
        service.drain(0);
        service.tick(10 * 60_000L, 10);   // too soon
        assertTrue(service.drain(10 * 60_000L).samples().isEmpty());
        service.tick(HOUR, 10);           // due
        PendingWrites writes = service.drain(HOUR);
        assertEquals(1, writes.samples().size());
        assertEquals(1, writes.states().size());
    }

    @Test
    void failedBatchesCanBeRequeued() {
        service.recordHarvest(key, ResourceKind.FISH, 1, 0);
        PendingWrites writes = service.drain(0);
        assertTrue(service.drain(0).isEmpty());
        service.requeue(writes);
        PendingWrites again = service.drain(0);
        assertEquals(writes.states().size(), again.states().size());
        assertEquals(writes.samples().size(), again.samples().size());
    }

    @Test
    void restoreRebuildsStateFromStorage() {
        service.recordHarvest(key, ResourceKind.FISH, 80, 0);
        service.tick(HOUR, 10);
        PendingWrites writes = service.drain(HOUR);

        EcosystemService restarted = new EcosystemService(EcosystemSettings.defaults());
        restarted.restore(new LoadedData(
                writes.states(), writes.samples()));
        assertEquals(1, restarted.regionCount());
        double before = service.fraction(key, ResourceKind.FISH, 2 * HOUR);
        double after = restarted.fraction(key, ResourceKind.FISH, 2 * HOUR);
        assertEquals(before, after, 0.01);
    }

    /** The server was off for longer than the retention, so the state is loaded without samples. */
    @Test
    void aRegionWhoseSamplesExpiredIsSampledAgain() {
        service.recordHarvest(key, ResourceKind.FISH, 80, 0);
        EcosystemService restarted = new EcosystemService(EcosystemSettings.defaults());
        restarted.restore(new LoadedData(service.drain(0).states(), List.of()));
        restarted.tick(30 * DAY, 10);
        assertEquals(1, restarted.drain(30 * DAY).samples().size());
    }

    @Test
    void loweringACapacityDoesNotLeaveHealthAbove100Percent() {
        service.updateSettings(forestWithCapacity(1500));
        service.recordHarvest(key, ResourceKind.FOREST, 100, 0);
        service.updateSettings(forestWithCapacity(1000));
        assertEquals(1.0, service.fraction(key, ResourceKind.FOREST, 0), 1e-9);
        service.recordHarvest(key, ResourceKind.FOREST, 100, HOUR);
        assertEquals(0.9, service.fraction(key, ResourceKind.FOREST, HOUR), 1e-9);
    }

    /** Like the bundled forest, it does not grow by itself. */
    private static EcosystemSettings forestWithCapacity(double capacity) {
        EcosystemSettings d = EcosystemSettings.defaults();
        return new EcosystemSettings(8, d.ignoredWorlds(), d.ignoredGameModes(), 30, 50, 1.0,
                30.0, 12.0, 60, 7, 24, 0.02, 30, false, 0.3, "x", Set.of(), true, Set.of(),
                Map.of(ResourceKind.FOREST,
                        new ResourceParams(capacity, 0, 1.0, 0.05, 0.5, 0.15, 1.0)));
    }

    @Test
    void adminCanSetHealth() {
        service.setFraction(key, ResourceKind.FOREST, 0.1, 0);
        assertEquals(0.1, service.fraction(key, ResourceKind.FOREST, 0), 1e-9);
        service.setFraction(key, ResourceKind.FOREST, 7.0, 0);
        assertEquals(1.0, service.fraction(key, ResourceKind.FOREST, 0), 1e-9);
    }

    @Test
    void statusCrossingIsReportedOnceNotOnFirstObservation() {
        // First harvest only establishes a baseline (HEALTHY); no crossing yet.
        assertEquals(null, service.recordHarvest(key, ResourceKind.FISH, 1, 0));

        // Harvest down to just under half capacity (strained-below is 0.5 of 200).
        EcosystemService.RegionCrossing crossing = null;
        for (int i = 0; i < 100; i++) {
            crossing = service.recordHarvest(key, ResourceKind.FISH, 1, 0);
        }
        assertEquals(new EcosystemService.RegionCrossing(
                key, ResourceKind.FISH, Status.HEALTHY, Status.STRAINED), crossing);

        // A further harvest that stays STRAINED reports no crossing.
        assertEquals(null, service.recordHarvest(key, ResourceKind.FISH, 1, 0));
    }

    @Test
    void hoveringAroundAThresholdAlertsOnce() {
        service.recordHarvest(key, ResourceKind.FISH, 99, 0);
        int alerts = 0;
        for (int i = 0; i < 20; i++) {
            alerts += service.recordHarvest(key, ResourceKind.FISH, 2, 0) != null ? 1 : 0;
            alerts += service.recordRecovery(key, ResourceKind.FISH, 2, 0) != null ? 1 : 0;
        }
        assertEquals(1, alerts);
        // A clear recovery is still announced.
        assertEquals(Status.HEALTHY,
                service.recordRecovery(key, ResourceKind.FISH, 30, 0).to());
    }

    @Test
    void recoveryDoesNotCreateUntouchedRegions() {
        assertEquals(null, service.recordRecovery(key, ResourceKind.FOREST, 5, 0));
        assertEquals(0, service.regionCount());
    }

    @Test
    void worstListsLeastHealthyFirst() {
        RegionKey other = new RegionKey(key.world(), 1, 0);
        service.recordHarvest(key, ResourceKind.FISH, 10, 0);
        service.recordHarvest(other, ResourceKind.FISH, 150, 0);
        var worst = service.worst(0, 5, null);
        assertEquals(other, worst.get(0).key());
        assertEquals(2, worst.size());
        assertEquals(1, service.worst(0, 1, null).size());
    }

    @Test
    void disabledResourcesAreIgnored() {
        EcosystemSettings base = EcosystemSettings.defaults();
        var onlyForest = new java.util.EnumMap<ResourceKind, dev.example.ecosystem.domain.ResourceParams>(ResourceKind.class);
        onlyForest.put(ResourceKind.FOREST, base.params(ResourceKind.FOREST));
        EcosystemService svc = new EcosystemService(new EcosystemSettings(
                base.regionSizeChunks(), base.ignoredWorlds(), base.ignoredGameModes(),
                base.simTickIntervalSeconds(), base.regionsPerTick(), base.timeScale(),
                base.maxCatchupDays(), base.consumptionHalfLifeHours(),
                base.sampleIntervalMinutes(), base.retentionDays(), base.trendWindowHours(),
                base.trendThreshold(), base.flushIntervalSeconds(), false, 0.3, "x", java.util.Set.of(),
                true, java.util.Set.of(ResourceKind.FOREST), onlyForest));
        svc.recordHarvest(key, ResourceKind.FISH, 5, 0);
        assertEquals(0, svc.regionCount());
        assertEquals(1, svc.view(key, 0).resources().size());
    }

    /** After a restart nothing was observed yet, and the harvest itself used to be the baseline. */
    @Test
    void theFirstHarvestAfterARestartCanCrossAThreshold() {
        service.recordHarvest(key, ResourceKind.FISH, 99, 0);
        EcosystemService restarted = new EcosystemService(EcosystemSettings.defaults());
        restarted.restore(new LoadedData(service.drain(0).states(), List.of()));
        assertEquals(new EcosystemService.RegionCrossing(
                key, ResourceKind.FISH, Status.HEALTHY, Status.STRAINED),
                restarted.recordHarvest(key, ResourceKind.FISH, 5, 0));
    }

    private static EcosystemService fishNeedingForest() {
        EcosystemSettings base = EcosystemSettings.defaults();
        Map<ResourceKind, ResourceParams> params = new EnumMap<>(ResourceKind.class);
        params.put(ResourceKind.FISH, new ResourceParams(200, 0.8, 1, 0.05, 0.5, 0.15, 0));
        params.put(ResourceKind.FOREST, new ResourceParams(1500, 0.8, 1, 0.05, 0.5, 0.15, 0));
        EcosystemService service = new EcosystemService(new EcosystemSettings(
                8, Set.of(), Set.of(), 30, 50, 1, 30, 12, 60, 7, 24, 0.02, 30,
                false, 0.3, "", Set.of(), true, Set.of(), params));
        service.updateEnvironment(new EnvironmentSettings(false, Map.of(), 0.25, 0.2,
                List.of(new EnvironmentSettings.Dependency(ResourceKind.FISH, ResourceKind.FOREST,
                        EnvironmentSettings.Effect.CAPACITY, 0.8)),
                EnvironmentSettings.Neighbors.NONE));
        return service;
    }

    /** Fish used to suffer all that time from how bad the forest was when the server stopped. */
    @Test
    void timeOfflineCountsLikeTimeOnlineForDependentResources() {
        for (int days : new int[] {5, 10}) {
            EcosystemService offline = fishNeedingForest();
            EcosystemService online = fishNeedingForest();
            for (EcosystemService s : List.of(offline, online)) {
                s.recordHarvest(key, ResourceKind.FISH, 1, 0);
                s.recordHarvest(key, ResourceKind.FOREST, 1425, 0);
            }
            for (long at = HOUR / 4; at <= days * DAY; at += HOUR / 4) {
                online.tick(at, 10);
            }
            double expected = online.fraction(key, ResourceKind.FISH, days * DAY);
            assertEquals(expected, offline.fraction(key, ResourceKind.FISH, days * DAY), 0.02);
            offline.tick(days * DAY, 10);
            assertEquals(expected, offline.fraction(key, ResourceKind.FISH, days * DAY), 0.02);
        }
    }

    @Test
    void catchUpOfDependentResourcesIsCappedToo() {
        EcosystemService a = fishNeedingForest();
        EcosystemService b = fishNeedingForest();
        for (EcosystemService s : List.of(a, b)) {
            s.recordHarvest(key, ResourceKind.FISH, 199, 0);
            s.recordHarvest(key, ResourceKind.FOREST, 1425, 0);
        }
        assertEquals(a.fraction(key, ResourceKind.FISH, 30 * DAY),
                b.fraction(key, ResourceKind.FISH, 300 * DAY), 1e-6);
    }

    @Test
    void timeToRecoverMatchesTheSimulation() {
        service.recordHarvest(key, ResourceKind.FISH, 150, 0);
        long until = service.millisUntil(key, ResourceKind.FISH, 0.5, 0).orElseThrow();
        assertTrue(service.fraction(key, ResourceKind.FISH, until) >= 0.5);
        assertTrue(service.fraction(key, ResourceKind.FISH, until - 2 * 60_000) < 0.5);
        service.recordHarvest(key, ResourceKind.FOREST, 1500, 0);
        assertTrue(service.millisUntil(key, ResourceKind.FOREST, 0.99, 0).isEmpty());
    }
}
