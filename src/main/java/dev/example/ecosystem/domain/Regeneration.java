package dev.example.ecosystem.domain;

/**
 * Elapsed-time resource model. Everything here is pure and Bukkit-free.
 *
 * <p>Regeneration is closed-form logistic growth, so the result depends only
 * on how much time has passed, not on how often the simulation was stepped.
 * Growth is slower when quantity is low or the region is near capacity, and is
 * further slowed by recent harvesting.
 */
public final class Regeneration {

    private static final double MILLIS_PER_DAY = 86_400_000.0;
    private static final double MILLIS_PER_HOUR = 3_600_000.0;

    private Regeneration() {
    }

    /**
     * Returns the state advanced to {@code nowMillis}. If no time has passed the
     * state is returned unchanged. If the clock moved backwards only its time is
     * corrected, or nothing would recover until the old time is reached again.
     *
     * @param timeScale        simulated days per real day
     * @param maxCatchupDays   cap on simulated days applied in one step
     * @param halfLifeHours    half-life of {@code recentConsumption}, in real hours
     */
    public static ResourceState advance(
            ResourceState state,
            ResourceParams params,
            long nowMillis,
            double timeScale,
            double maxCatchupDays,
            double halfLifeHours
    ) {
        long elapsed = nowMillis - state.lastSimMillis();
        if (elapsed == 0) {
            return state;
        }
        if (elapsed < 0) {
            return new ResourceState(state.quantity(), state.recentConsumption(),
                    state.totalConsumed(), nowMillis);
        }

        double days = Math.min(elapsed / MILLIS_PER_DAY * timeScale, maxCatchupDays);

        // Recent consumption decays exponentially during the step, so the slowdown
        // it causes is applied as the average pressure over the step. This keeps
        // one long step and many short steps close to each other.
        double hours = elapsed / MILLIS_PER_HOUR;
        double k = Math.log(2.0) / halfLifeHours;
        double decay = Math.exp(-k * hours);
        double averageFactor = (1.0 - decay) / (k * hours);

        double pressure = params.disturbanceSensitivity()
                * state.recentConsumption() * averageFactor / params.capacity();
        double rate = params.regenRatePerDay() / (1.0 + pressure);

        double seed = params.seedFraction() * params.capacity();
        // Without growth of its own a resource has no seed to grow from either.
        double start = rate > 0 ? Math.max(state.quantity(), seed) : state.quantity();
        double quantity = logistic(start, params.capacity(), rate, days);

        return new ResourceState(
                quantity,
                state.recentConsumption() * decay,
                state.totalConsumed(),
                nowMillis);
    }

    /** Removes {@code units * harvestCost} from the state and records the pressure. */
    public static ResourceState harvest(
            ResourceState state, ResourceParams params, double units) {
        double amount = Math.max(0.0, units) * params.harvestCost();
        return new ResourceState(
                Math.max(0.0, state.quantity() - amount),
                state.recentConsumption() + amount,
                state.totalConsumed() + amount,
                state.lastSimMillis());
    }

    /** Adds {@code units * harvestCost} back to the state, capped at capacity. */
    public static ResourceState recover(
            ResourceState state, ResourceParams params, double units) {
        double amount = Math.max(0.0, units) * params.harvestCost();
        return new ResourceState(
                Math.min(params.capacity(), state.quantity() + amount),
                state.recentConsumption(),
                state.totalConsumed(),
                state.lastSimMillis());
    }

    static double logistic(double q0, double capacity, double rate, double days) {
        if (q0 <= 0 || days <= 0) {
            return q0;
        }
        double decay = Math.exp(-rate * days);
        return capacity / (1.0 + (capacity - q0) / q0 * decay);
    }
}
