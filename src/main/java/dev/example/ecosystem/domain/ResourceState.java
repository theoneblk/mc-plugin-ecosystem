package dev.example.ecosystem.domain;

/**
 * Simulated state of one resource in one region.
 *
 * <p>The pair (quantity, lastSimMillis) is always self-consistent: the state at
 * any later time is a pure function of it, which makes updates idempotent and
 * safe to resume after a restart.
 *
 * @param quantity          current simulated quantity
 * @param recentConsumption harvest pressure that decays over time
 * @param totalConsumed     all-time units harvested (statistics only)
 * @param lastSimMillis     wall-clock time this state is valid for
 */
public record ResourceState(
        double quantity,
        double recentConsumption,
        double totalConsumed,
        long lastSimMillis
) {

    /** A pristine region: full capacity, no harvesting recorded. */
    public static ResourceState full(ResourceParams params, long nowMillis) {
        return new ResourceState(params.capacity(), 0.0, 0.0, nowMillis);
    }
}
