package dev.example.ecosystem;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.EcosystemService;
import dev.example.ecosystem.world.FakeWorld;
import dev.example.ecosystem.worldcore.WorldLink;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Crossings reach the WorldCore link even when Ecosystem's own alerts are off. */
class CrossingHistoryTest {

    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());
    private final WorldLink link = mock(WorldLink.class);
    private final EcosystemPlugin plugin = mock(EcosystemPlugin.class, CALLS_REAL_METHODS);
    private final RegionKey cell = new RegionKey(UUID.randomUUID(), 1, 2);

    CrossingHistoryTest() throws ReflectiveOperationException {
        doReturn(link).when(plugin).worldLink();
        // notifyCrossing reads the service field directly, so the field itself is set.
        Field service = EcosystemPlugin.class.getDeclaredField("service");
        service.setAccessible(true);
        service.set(plugin, fake.service);
        fake.configureAlerts(false);
    }

    @Test
    void depletionAndRecoveryAreToldToTheLinkWithAlertsOff() {
        EcosystemService.RegionCrossing depleted = new EcosystemService.RegionCrossing(
                cell, ResourceKind.FISH, Status.STRAINED, Status.DEPLETED);
        EcosystemService.RegionCrossing recovered = new EcosystemService.RegionCrossing(
                cell, ResourceKind.FISH, Status.DEPLETED, Status.HEALTHY);
        plugin.notifyCrossing(depleted, null);
        plugin.notifyCrossing(recovered, null);
        verify(link).recordCrossing(eq(depleted), anyLong());
        verify(link).recordCrossing(eq(recovered), anyLong());
        verify(link, times(2)).publishHealth(eq(cell), anyLong());
    }

    @Test
    void strainedIsPassedOnForTheLinkToIgnore() {
        plugin.notifyCrossing(new EcosystemService.RegionCrossing(
                cell, ResourceKind.FISH, Status.HEALTHY, Status.STRAINED), null);
        verify(link).recordCrossing(any(), anyLong());
    }

    @Test
    void nothingHappensForANullCrossing() {
        plugin.notifyCrossing(null, null);
        verify(link, never()).recordCrossing(any(), anyLong());
    }
}
