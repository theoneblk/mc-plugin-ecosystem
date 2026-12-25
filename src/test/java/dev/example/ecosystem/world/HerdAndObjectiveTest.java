package dev.example.ecosystem.world;

import dev.example.ecosystem.domain.ObjectiveRewards;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.ConservationService;
import org.bukkit.GameMode;
import org.bukkit.Server;
import org.bukkit.command.CommandException;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HerdAndObjectiveTest {

    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());

    /** The mocked server is shared by all tests. */
    @AfterEach
    void nobodyOnline() {
        online();
    }

    @BeforeEach
    void rewards() {
        when(fake.plugin.objectiveRewards()).thenReturn(rewards(false, 100, false,
                "give {player} emerald 3"));
    }

    private static ObjectiveRewards rewards(
            boolean helpersOnly, int experience, boolean automatic, String... commands) {
        return new ObjectiveRewards(true, 1.25, helpersOnly, experience, List.of(commands), 24,
                automatic, 0.6);
    }

    private void online(Player... players) {
        Server server = fake.plugin.getServer();
        doReturn(List.of(players)).when(server).getOnlinePlayers();
    }

    private void harvest(double units) {
        fake.service.recordHarvest(
                fake.region, ResourceKind.WILDLIFE, units, System.currentTimeMillis());
    }

    private int animalsAfterManyRuns() {
        HerdPlacer placer = new HerdPlacer(fake.plugin, block -> "plains");
        for (int i = 0; i < 50; i++) {
            placer.run();
        }
        return fake.spawned.size();
    }

    @Test
    void herdsReturnToRecoveringRegionsUpToTheDailyLimit() {
        harvest(300);
        int animals = animalsAfterManyRuns();
        assertTrue(animals >= 4 && animals <= 8, "two herds of 2 to 4, got " + animals);
    }

    @Test
    void herdsStayAwayFromStrainedAndUntouchedRegions() {
        assertEquals(0, animalsAfterManyRuns());
        harvest(1000);
        assertEquals(0, animalsAfterManyRuns());
    }

    @Test
    void reachingAnObjectivePaysPresentPlayersOnceAndSpeedsRecovery() {
        Server server = fake.plugin.getServer();
        ObjectiveTask task = new ObjectiveTask(fake.plugin);
        harvest(750);
        fake.conservation.setObjective(fake.region, ResourceKind.WILDLIFE, 0.8);
        task.run();
        assertFalse(fake.service.isThriving(fake.region));

        fake.service.recordRecovery(
                fake.region, ResourceKind.WILDLIFE, 600, System.currentTimeMillis());
        task.run(); // nobody is there yet, so the payout waits
        assertTrue(fake.service.isThriving(fake.region));
        Player player = fake.player(GameMode.SURVIVAL);
        fake.players.add(player);
        task.run();
        task.run();
        verify(player, times(1)).giveExp(100);
        verify(server, times(1)).dispatchCommand(any(), eq("give Tester emerald 3"));
    }

    @Test
    void nothingIsPaidForAnObjectiveThatWasAlreadyMet() {
        Player player = fake.player(GameMode.SURVIVAL);
        fake.players.add(player);
        fake.conservation.setObjective(fake.region, ResourceKind.WILDLIFE, 0.8);
        new ObjectiveTask(fake.plugin).run();
        verify(player, never()).giveExp(anyInt());
    }

    @Test
    void aBrokenRewardCommandDoesNotStopTheOthers() {
        Server server = fake.plugin.getServer();
        when(fake.plugin.getLogger()).thenReturn(java.util.logging.Logger.getLogger("test"));
        when(fake.plugin.objectiveRewards()).thenReturn(rewards(
                false, 0, false, "broken", "works {player}"));
        when(server.dispatchCommand(any(), eq("broken"))).thenThrow(new CommandException("no"));
        fake.players.add(fake.player(GameMode.SURVIVAL));
        harvest(750);
        fake.conservation.setObjective(fake.region, ResourceKind.WILDLIFE, 0.8);
        ObjectiveTask task = new ObjectiveTask(fake.plugin);
        task.run();
        fake.service.recordRecovery(
                fake.region, ResourceKind.WILDLIFE, 600, System.currentTimeMillis());
        task.run();
        verify(server).dispatchCommand(any(), eq("works Tester"));
        assertTrue(fake.service.isThriving(fake.region));
    }

    private void restore(Player by, double units) {
        fake.service.recordRecovery(
                fake.region, ResourceKind.WILDLIFE, units, System.currentTimeMillis());
        if (fake.conservation.isWorkedOn(fake.region, ResourceKind.WILDLIFE)) {
            fake.helpers.helped(fake.region, ResourceKind.WILDLIFE, by.getUniqueId(), units);
        }
    }

    @Test
    void helpersAreRewardedOnceTheyAreOnlineAndBystandersAreNot() {
        when(fake.plugin.objectiveRewards()).thenReturn(rewards(true, 100, false));
        Player helper = fake.player(GameMode.SURVIVAL);
        Player token = fake.player(GameMode.SURVIVAL);
        Player bystander = fake.player(GameMode.SURVIVAL);
        fake.players.add(bystander);
        online(bystander, token);
        ObjectiveTask task = new ObjectiveTask(fake.plugin);
        harvest(1000);
        fake.conservation.setObjective(fake.region, ResourceKind.WILDLIFE, 0.8);
        task.run();
        restore(helper, 800);
        restore(token, 1);
        task.run();
        verify(bystander, never()).giveExp(anyInt());
        verify(token, never()).giveExp(anyInt());

        online(bystander, token, helper);
        task.run();
        task.run();
        verify(helper, times(1)).giveExp(100);
        assertTrue(fake.helpers.helpers(fake.region, ResourceKind.WILDLIFE).isEmpty());
    }

    /** Each run looks at one resource. */
    private static void runForEveryKind(ObjectiveTask task) {
        for (ResourceKind ignored : ResourceKind.values()) {
            task.run();
        }
    }

    @Test
    void depletedRegionsStartTheirOwnGoalWhichEndsWhenReached() {
        harvest(1400);
        runForEveryKind(new ObjectiveTask(fake.plugin)); // off by default
        assertTrue(fake.conservation.objectives(fake.region).isEmpty());

        when(fake.plugin.objectiveRewards()).thenReturn(rewards(true, 100, true));
        ObjectiveTask task = new ObjectiveTask(fake.plugin);
        runForEveryKind(task);
        assertEquals(Map.of(ResourceKind.WILDLIFE, new ConservationService.Objective(0.6, true)),
                fake.conservation.objectives(fake.region));
        Player helper = fake.player(GameMode.SURVIVAL);
        online(helper);
        restore(helper, 1000);
        task.run();
        verify(helper, times(1)).giveExp(100);
        assertTrue(fake.conservation.objectives(fake.region).isEmpty());
        assertFalse(fake.service.isThriving(fake.region));

        harvest(1400); // depleted again within the cooldown
        runForEveryKind(task);
        assertTrue(fake.conservation.objectives(fake.region).isEmpty());
        assertTrue(fake.conservation.startAutomatic(fake.region, ResourceKind.WILDLIFE, 0.6,
                System.currentTimeMillis() + 25 * 3_600_000L, 24 * 3_600_000L));
    }

    @Test
    void anAutomaticGoalNeverReplacesAnAdminsObjective() {
        fake.conservation.setObjective(fake.region, ResourceKind.WILDLIFE, 0.9);
        assertFalse(fake.conservation.startAutomatic(
                fake.region, ResourceKind.WILDLIFE, 0.6, 0, 0));
        assertEquals(0.9, fake.conservation.objectives(fake.region)
                .get(ResourceKind.WILDLIFE).target());
    }
}
