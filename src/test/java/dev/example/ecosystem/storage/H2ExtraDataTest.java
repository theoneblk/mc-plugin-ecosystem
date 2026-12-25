package dev.example.ecosystem.storage;

import dev.example.ecosystem.domain.*;
import dev.example.worldcore.api.BiomeGroup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class H2ExtraDataTest {

    @TempDir
    Path dir;
    @Test
    void roundTripsAndDeletes() throws Exception {
        UUID world = UUID.randomUUID();
        RegionKey region = new RegionKey(world, -1, 2);
        ExtraData data = ExtraData.empty();
        data.ores().add(new ExtraData.Ore(region, OreType.IRON, new OreState(9, 4, 1, 2, 5)));
        data.chunks().add(new ChunkRef(world, -3, 4));
        data.placed().add(new ExtraData.Placed(new BlockPos(world, 1, -2, 3), true));
        data.minedSpots().add(new ExtraData.MinedSpot(
                new BlockPos(world, 5, -10, 7), OreType.DIAMOND, "DEEPSLATE", true));
        data.habitats().add(new ExtraData.HabitatRow(region, new Habitat(BiomeGroup.RIVER, 0.5)));
        data.reserves().add(new ExtraData.Reserve(region, true));
        data.objectives().add(new ExtraData.Objective(region, ResourceKind.SOIL, 0.5, true, 77, true));
        data.bareGround().add(new ExtraData.BareGround(new BlockPos(world, 8, 64, 9), true));

        UUID player = UUID.randomUUID();
        BlockPos sapling = new BlockPos(world, 3, 65, 4);
        data.contributions().add(new ExtraData.PlayerTotal(
                player, ResourceKind.FISH, new Contribution(4, 2.5)));
        data.goalHelp().add(new ExtraData.GoalHelp(region, ResourceKind.FISH, player, 2.5));
        data.owedRewards().add(new ExtraData.OwedReward(player, ResourceKind.SOIL, 2));
        data.dailyLimits().add(new ExtraData.DailyLimit(region, ResourceKind.FOREST, 1234, 7));
        data.saplings().add(new ExtraData.Sapling(sapling, player));

        try (H2EcosystemRepository repo =
                     new H2EcosystemRepository(dir.resolve("db"))) {
            repo.write(new PendingWrites(List.of(), List.of(), 0, data));
            assertEquals(data, repo.loadExtra());

            ExtraData removal = ExtraData.empty();
            removal.placed().add(new ExtraData.Placed(new BlockPos(world, 1, -2, 3), false));
            removal.minedSpots().add(new ExtraData.MinedSpot(
                    new BlockPos(world, 5, -10, 7), OreType.DIAMOND, "DEEPSLATE", false));
            removal.reserves().add(new ExtraData.Reserve(region, false));
            removal.objectives().add(new ExtraData.Objective(region, ResourceKind.SOIL, null, false, 0, false));
            removal.bareGround().add(new ExtraData.BareGround(new BlockPos(world, 8, 64, 9), false));
            removal.goalHelp().add(
                    new ExtraData.GoalHelp(region, ResourceKind.FISH, player, null));
            removal.owedRewards().add(new ExtraData.OwedReward(player, ResourceKind.SOIL, 0));
            removal.dailyLimits().add(
                    new ExtraData.DailyLimit(region, ResourceKind.FOREST, 0, 0));
            removal.saplings().add(new ExtraData.Sapling(sapling, null));
            repo.write(new PendingWrites(List.of(), List.of(), 0, removal));
            ExtraData after = repo.loadExtra();
            assertTrue(after.placed().isEmpty() && after.minedSpots().isEmpty()
                    && after.reserves().isEmpty() && after.objectives().isEmpty()
                    && after.bareGround().isEmpty() && after.saplings().isEmpty()
                    && after.goalHelp().isEmpty() && after.owedRewards().isEmpty()
                    && after.dailyLimits().isEmpty());
            assertEquals(data.contributions(), after.contributions());
        }
    }
}
