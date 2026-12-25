package dev.example.ecosystem.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.example.ecosystem.domain.RegionArea;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.ExtraData;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConservationServiceTest {

    private final RegionKey region = new RegionKey(UUID.randomUUID(), 0, 0);
    private final ConservationService service = new ConservationService();

    @Test
    void autoReserveProtectsIndependentlyOfManualReserve() {
        service.setAutoReserves(List.of(new RegionArea(region.world(), -1, 1, 0, 0)));
        assertTrue(service.isReserve(region));

        // Admin can still flip the manual flag; it does not clear the auto reserve.
        service.setReserve(region, false);
        assertTrue(service.isReserve(region));

        service.setAutoReserves(List.of());
        assertFalse(service.isReserve(region));
    }

    private boolean payable(double fraction, long now) {
        return service.isPayable(region, ResourceKind.FISH, fraction, now, 1000);
    }

    @Test
    void objectivesPayOnlyAfterARealRecoveryAndACooldown() {
        service.setObjective(region, ResourceKind.FISH, 0.8);
        assertFalse(payable(0.9, 1), "already met when it was set");
        assertFalse(payable(0.5, 2));
        assertTrue(payable(0.8, 3));
        service.paid(region, ResourceKind.FISH, 3);
        assertFalse(payable(0.9, 5000), "has not dropped since");
        service.paid(region, ResourceKind.FISH, 5000);
        assertFalse(payable(0.5, 5001));
        assertFalse(payable(0.9, 5002), "cooldown");
        assertTrue(payable(0.9, 6000));
    }

    @Test
    void aClockThatWasWronglyAheadDoesNotBlockObjectives() {
        service.setObjective(region, ResourceKind.FISH, 0.8);
        service.paid(region, ResourceKind.FISH, 1_000_000);
        assertFalse(payable(0.5, 1));
        assertTrue(payable(0.9, 2));

        assertTrue(service.startAutomatic(region, ResourceKind.FOREST, 0.6, 1, 1000));
        service.paid(region, ResourceKind.FOREST, 1_000_000);
        assertTrue(service.startAutomatic(region, ResourceKind.FOREST, 0.6, 2, 1000));
    }

    @Test
    void objectiveProgressSurvivesARestart() {
        service.setObjective(region, ResourceKind.FISH, 0.8);
        payable(0.5, 1);
        ExtraData saved = ExtraData.empty();
        service.drain(saved);
        ConservationService restarted = new ConservationService();
        restarted.restore(saved);
        assertTrue(restarted.isPayable(region, ResourceKind.FISH, 0.8, 2, 1000));
        service.setObjective(region, ResourceKind.FISH, null);
        assertTrue(service.regionsWithObjectives().isEmpty());
    }

    @Test
    void manualReserveWorksOnItsOwn() {
        assertFalse(service.isReserve(region));
        service.setReserve(region, true);
        assertTrue(service.isReserve(region));
        service.setReserve(region, false);
        assertFalse(service.isReserve(region));
    }
}
