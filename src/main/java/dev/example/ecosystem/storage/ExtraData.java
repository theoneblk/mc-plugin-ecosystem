package dev.example.ecosystem.storage;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.Habitat;
import dev.example.ecosystem.domain.OreState;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Ore, habitat, conservation and player rows, used both for loading and for saving.
 * A batch is filled on the main thread and not touched after it is handed over.
 */
public record ExtraData(
        List<Ore> ores,
        List<ChunkRef> chunks,
        List<Placed> placed,
        List<MinedSpot> minedSpots,
        List<HabitatRow> habitats,
        List<Reserve> reserves,
        List<Objective> objectives,
        List<BareGround> bareGround,
        List<PlayerTotal> contributions,
        List<Sapling> saplings,
        List<GoalHelp> goalHelp,
        List<OwedReward> owedRewards,
        List<DailyLimit> dailyLimits
) {

    public record Ore(RegionKey region, OreType ore, OreState state) {
    }

    public record Placed(BlockPos pos, boolean present) {
    }

    /** A spot ore was mined from, kept so {@code exact}/{@code mixed} placement can reuse it. */
    public record MinedSpot(BlockPos pos, OreType ore, String host, boolean present) {
    }

    public record HabitatRow(RegionKey region, Habitat habitat) {
    }

    public record Reserve(RegionKey region, boolean present) {
    }

    /** A null target removes the objective. */
    public record Objective(RegionKey region, ResourceKind kind, Double target,
                            boolean armed, long paidAt, boolean automatic) {
    }

    /** A grass block Ecosystem turned into coarse dirt. */
    public record BareGround(BlockPos pos, boolean present) {
    }

    public record PlayerTotal(UUID player, ResourceKind kind, Contribution total) {
    }

    /** A sapling a player planted. A null planter removes it. */
    public record Sapling(BlockPos pos, UUID planter) {
    }

    /** Net units a player restored for a running objective. Null units remove it. */
    public record GoalHelp(RegionKey region, ResourceKind kind, UUID player, Double units) {
    }

    /** Rewards a player gets when next online. A count of 0 removes it. */
    public record OwedReward(UUID player, ResourceKind kind, int count) {
    }

    /** Changes made in a region since {@code start}, for limits per day. A use of 0 removes it. */
    public record DailyLimit(RegionKey region, ResourceKind kind, long start, int used) {
    }

    public static ExtraData empty() {
        return new ExtraData(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>());
    }

    public boolean isEmpty() {
        return ores.isEmpty() && chunks.isEmpty() && placed.isEmpty() && minedSpots.isEmpty()
                && habitats.isEmpty() && reserves.isEmpty() && objectives.isEmpty()
                && bareGround.isEmpty() && contributions.isEmpty()
                && saplings.isEmpty() && goalHelp.isEmpty() && owedRewards.isEmpty()
                && dailyLimits.isEmpty();
    }
}
