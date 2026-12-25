package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.EcosystemRepository;
import dev.example.ecosystem.storage.ExtraData;
import dev.example.ecosystem.storage.H2EcosystemRepository;
import dev.example.ecosystem.storage.PendingWrites;
import dev.example.ecosystem.storage.StorageWriter;
import dev.example.worldcore.api.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class DailyLimitServiceTest {

    private static final long DAY = 86_400_000L;

    @TempDir
    Path dir;

    private final RegionKey region = new RegionKey(UUID.randomUUID(), -1, 2);
    private final DailyLimitService limits = new DailyLimitService();

    private int left(DailyLimitService service, ResourceKind kind, long now) {
        return service.remaining(region, kind, 24, now);
    }

    private static ExtraData drain(DailyLimitService service, long now) {
        ExtraData out = ExtraData.empty();
        service.drain(out, now);
        return out;
    }

    private static PendingWrites batch(ExtraData extra) {
        return new PendingWrites(List.of(), List.of(), 0, extra);
    }

    @Test
    void limitsRunOutAndRenewDaily() {
        limits.spend(region, ResourceKind.FOREST, 3, 0);
        limits.spend(region, ResourceKind.FOREST, 20, 1000);
        assertEquals(1, left(limits, ResourceKind.FOREST, 2000));
        limits.spend(region, ResourceKind.FOREST, 5, 3000);
        assertEquals(0, left(limits, ResourceKind.FOREST, 4000));
        assertEquals(24, left(limits, ResourceKind.WILDLIFE, 4000));
        assertEquals(24, left(limits, ResourceKind.FOREST, DAY));
    }

    @Test
    void onlyChangesAreSaved() {
        limits.spend(region, ResourceKind.FOREST, 3, 1000);
        assertEquals(List.of(new ExtraData.DailyLimit(region, ResourceKind.FOREST, 1000, 3)),
                drain(limits, 2000).dailyLimits());
        assertTrue(drain(limits, 3000).isEmpty());
        // The day ended while the server was running: the row goes too.
        assertEquals(List.of(new ExtraData.DailyLimit(region, ResourceKind.FOREST, 0, 0)),
                drain(limits, 1000 + DAY).dailyLimits());
        assertTrue(drain(limits, 2000 + DAY).isEmpty());
    }

    @Test
    void aClockThatWasFarAheadDoesNotBlockARegion() {
        ExtraData stored = ExtraData.empty();
        stored.dailyLimits().add(
                new ExtraData.DailyLimit(region, ResourceKind.FOREST, 400 * DAY, 24));
        limits.restore(stored, DAY);
        assertEquals(24, left(limits, ResourceKind.FOREST, DAY));
    }

    @Test
    void aFailedSaveIsRetriedWithTheLatestCount() throws StorageException {
        EcosystemRepository broken = mock(EcosystemRepository.class);
        doThrow(new StorageException("simulated", null)).when(broken).write(any());
        limits.spend(region, ResourceKind.FOREST, 5, 1000);
        StorageWriter writer = new StorageWriter(broken, Logger.getLogger("test"));
        writer.submit(batch(drain(limits, 2000)));
        writer.shutdown();
        limits.spend(region, ResourceKind.FOREST, 2, 3000); // while the batch was away
        writer.takeFailed().forEach(failed -> limits.requeue(failed.extra()));

        try (H2EcosystemRepository repo = new H2EcosystemRepository(dir.resolve("db"))) {
            repo.write(batch(drain(limits, 4000)));
            DailyLimitService restarted = new DailyLimitService();
            restarted.restore(repo.loadExtra(), 5000);
            assertEquals(17, left(restarted, ResourceKind.FOREST, 5000));

            // A failed delete is retried as well.
            ExtraData lost = drain(limits, 1000 + DAY);
            limits.requeue(lost);
            repo.write(batch(drain(limits, 2000 + DAY)));
            assertEquals(List.of(), repo.loadExtra().dailyLimits());
        }
    }
}
