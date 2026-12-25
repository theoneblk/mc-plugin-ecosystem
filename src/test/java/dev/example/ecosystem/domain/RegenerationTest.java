package dev.example.ecosystem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RegenerationTest {

    private static final long DAY = 86_400_000L;
    private static final long HOUR = 3_600_000L;

    private final ResourceParams params = new ResourceParams(100, 0.4, 1.0, 0.05, 0.5, 0.15, 1.0);

    private ResourceState advance(ResourceState s, long now) {
        return Regeneration.advance(s, params, now, 1.0, 30.0, 12.0);
    }

    @Test
    void noElapsedTimeLeavesStateUnchanged() {
        ResourceState s = new ResourceState(40, 5, 10, 1000);
        assertSame(s, advance(s, 1000));
    }

    /** Otherwise nothing would recover until real time caught up with the wrong clock. */
    @Test
    void recoversAgainAfterTheClockWasWronglyAhead() {
        ResourceState ahead = new ResourceState(40, 5, 10, 365 * DAY);
        ResourceState corrected = advance(ahead, DAY);
        assertEquals(new ResourceState(40, 5, 10, DAY), corrected);
        assertTrue(advance(corrected, 2 * DAY).quantity() > 40);
    }

    @Test
    void recoversTowardCapacityAndNeverExceedsIt() {
        ResourceState s = new ResourceState(20, 0, 0, 0);
        ResourceState later = advance(s, 5 * DAY);
        assertTrue(later.quantity() > 20);
        assertTrue(later.quantity() <= 100);
        ResourceState muchLater = advance(s, 60 * DAY);
        assertEquals(100.0, muchLater.quantity(), 0.5);
    }

    @Test
    void fullyDepletedRegionStillRecoversFromSeed() {
        ResourceState s = new ResourceState(0, 0, 0, 0);
        assertTrue(advance(s, 10 * DAY).quantity() > 5.0);
    }

    @Test
    void recoveryIsSlowestNearEmptyAndNearFull() {
        double nearEmpty = advance(new ResourceState(6, 0, 0, 0), DAY).quantity() - 6;
        double middle = advance(new ResourceState(50, 0, 0, 0), DAY).quantity() - 50;
        double nearFull = advance(new ResourceState(98, 0, 0, 0), DAY).quantity() - 98;
        assertTrue(middle > nearEmpty);
        assertTrue(middle > nearFull);
    }

    @Test
    void resultDoesNotDependOnHowOftenTheSimulationRuns() {
        ResourceState start = new ResourceState(30, 0, 0, 0);
        ResourceState oneStep = advance(start, 2 * DAY);
        ResourceState manySteps = start;
        for (int hour = 1; hour <= 48; hour++) {
            manySteps = advance(manySteps, hour * HOUR);
        }
        assertEquals(oneStep.quantity(), manySteps.quantity(), 1e-6);
    }

    @Test
    void longStepAndShortStepsAgreeEvenUnderHarvestPressure() {
        ResourceState start = new ResourceState(60, 80, 0, 0);
        double oneStep = advance(start, 2 * DAY).quantity();
        ResourceState many = start;
        for (int minute = 1; minute <= 48 * 60; minute += 1) {
            many = advance(many, minute * 60_000L);
        }
        assertEquals(oneStep, many.quantity(), 0.5);
    }

    @Test
    void recentHarvestingSlowsRegeneration() {
        ResourceState calm = new ResourceState(40, 0, 0, 0);
        ResourceState pressured = new ResourceState(40, 60, 0, 0);
        assertTrue(advance(calm, DAY).quantity() > advance(pressured, DAY).quantity());
    }

    @Test
    void recentConsumptionDecaysByHalfLife() {
        ResourceState s = new ResourceState(50, 8, 0, 0);
        ResourceState later = advance(s, 12 * HOUR);
        assertEquals(4.0, later.recentConsumption(), 1e-9);
    }

    @Test
    void catchupIsCapped() {
        ResourceParams slow = new ResourceParams(100, 0.01, 1.0, 0.05, 0.5, 0.15, 0);
        ResourceState s = new ResourceState(10, 0, 0, 0);
        ResourceState capped = Regeneration.advance(s, slow, 1000 * DAY, 1.0, 5.0, 12.0);
        ResourceState exact = Regeneration.advance(s, slow, 5 * DAY, 1.0, 5.0, 12.0);
        assertEquals(exact.quantity(), capped.quantity(), 1e-9);
    }

    @Test
    void timeScaleSpeedsUpRecovery() {
        ResourceState s = new ResourceState(20, 0, 0, 0);
        double normal = Regeneration.advance(s, params, DAY, 1.0, 30, 12).quantity();
        double fast = Regeneration.advance(s, params, DAY, 4.0, 30, 12).quantity();
        assertTrue(fast > normal);
    }

    @Test
    void harvestRemovesCostAndRecordsPressure() {
        ResourceParams costly = new ResourceParams(100, 0.4, 2.5, 0.05, 0.5, 0.15, 1.0);
        ResourceState after = Regeneration.harvest(new ResourceState(50, 1, 3, 0), costly, 2);
        assertEquals(45.0, after.quantity(), 1e-9);
        assertEquals(6.0, after.recentConsumption(), 1e-9);
        assertEquals(8.0, after.totalConsumed(), 1e-9);
    }

    @Test
    void harvestNeverGoesBelowZero() {
        ResourceState after = Regeneration.harvest(new ResourceState(0.5, 0, 0, 0), params, 3);
        assertEquals(0.0, after.quantity());
    }

    @Test
    void withoutGrowthAnEmptyRegionStaysEmpty() {
        ResourceParams still = new ResourceParams(100, 0, 1.0, 0.05, 0.5, 0.15, 1.0);
        ResourceState later = Regeneration.advance(
                new ResourceState(0, 0, 0, 0), still, 10 * DAY, 1.0, 30.0, 12.0);
        assertEquals(0.0, later.quantity());
    }
}
