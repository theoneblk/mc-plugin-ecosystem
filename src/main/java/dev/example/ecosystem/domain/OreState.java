package dev.example.ecosystem.domain;

/**
 * Ore bookkeeping for one ore type in one region.
 *
 * @param original natural ore blocks counted when chunks were first generated
 * @param remaining natural (not player-placed) ore blocks still there
 * @param used      regenerations consumed
 * @param pending   blocks of the current regeneration still waiting for a loaded chunk
 * @param regenAt   start of the current cooldown window: when the ore was first counted,
 *                  or when the last regeneration happened. Ticks on elapsed time alone,
 *                  not on whether anything was actually mined.
 */
public record OreState(int original, int remaining, int used, int pending, long regenAt) {
    public static final OreState EMPTY = new OreState(0, 0, 0, 0, 0);
}
