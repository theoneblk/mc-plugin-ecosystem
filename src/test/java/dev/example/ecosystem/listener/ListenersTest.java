package dev.example.ecosystem.listener;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.OreSettings;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.PlayerSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.WorldEffects;
import dev.example.ecosystem.service.OreService;
import dev.example.ecosystem.worldcore.WorldLink;
import dev.example.ecosystem.world.FakeWorld;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.ExplosionResult;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Cod;
import org.bukkit.entity.Cow;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Feeds events to the listeners. Every resource holds 1500 units and does not regrow. */
class ListenersTest {

    private static final double CAPACITY = 1500;

    private final FakeWorld fake = new FakeWorld(WorldEffects.defaults());
    private final Player player = fake.player(GameMode.SURVIVAL);
    private final ForestListener forest = new ForestListener(fake.plugin);
    private final NatureListener nature = new NatureListener(fake.plugin);
    private final OreListener ore = new OreListener(fake.plugin);
    private final RestorationListener restoration = new RestorationListener(fake.plugin);

    private Block block(int x, Material type) {
        fake.set(x, 70, 5, type);
        return fake.block(x, 70, 5);
    }

    private void missing(ResourceKind kind, double units) {
        assertEquals(units, (1 - fake.health(kind)) * CAPACITY, 1e-6, kind + " missing");
    }

    private void harvest(ResourceKind kind, double units) {
        fake.service.recordHarvest(fake.region, kind, units, System.currentTimeMillis());
    }

    /** Same order as EcosystemPlugin registers them. */
    private void breakBlock(Block block, Player by) {
        BlockBreakEvent event = mock(BlockBreakEvent.class);
        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(by);
        forest.onBlockBreak(event);
        nature.onBreak(event);
        ore.onBreak(event);
    }

    private void place(Block block) {
        BlockPlaceEvent event = mock(BlockPlaceEvent.class);
        when(event.getBlockPlaced()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        forest.onPlace(event);
        ore.onPlace(event);
        restoration.onPlant(event);
    }

    @Test
    void onlyNaturalLogsCountAsLogging() {
        breakBlock(block(1, Material.OAK_LOG), player);
        missing(ResourceKind.FOREST, 1);
        Block built = block(2, Material.OAK_LOG);
        place(built);
        breakBlock(built, player);
        missing(ResourceKind.FOREST, 1);
        breakBlock(built, player); // marker is gone: a natural log there counts again
        missing(ResourceKind.FOREST, 2);
        breakBlock(block(3, Material.OAK_LOG), fake.player(GameMode.CREATIVE));
        missing(ResourceKind.FOREST, 2);
    }

    @Test
    void fireAndExplosionsTakeTrees() {
        BlockBurnEvent burn = mock(BlockBurnEvent.class);
        Block burning = block(1, Material.OAK_LOG);
        when(burn.getBlock()).thenReturn(burning);
        forest.onBurn(burn);
        Block built = block(2, Material.OAK_LOG);
        place(built);
        when(burn.getBlock()).thenReturn(built);
        forest.onBurn(burn);
        missing(ResourceKind.FOREST, 1);
        assertTrue(!fake.ores.isPlayerPlaced(new BlockPos(fake.region.world(), 2, 70, 5)));

        EntityExplodeEvent blast = mock(EntityExplodeEvent.class);
        List<Block> blocks = List.of(block(3, Material.OAK_LOG), block(4, Material.STONE));
        when(blast.blockList()).thenReturn(blocks);
        when(blast.getExplosionResult()).thenReturn(ExplosionResult.TRIGGER_BLOCK);
        forest.onEntityExplode(blast);
        missing(ResourceKind.FOREST, 1);
        when(blast.getExplosionResult()).thenReturn(ExplosionResult.DESTROY);
        forest.onEntityExplode(blast);
        missing(ResourceKind.FOREST, 2);
    }

    private static BlockState state(Material type) {
        BlockState state = mock(BlockState.class);
        when(state.getType()).thenReturn(type);
        return state;
    }

    @Test
    void grownTreesRestoreTheirLogs() {
        harvest(ResourceKind.FOREST, 100);
        StructureGrowEvent event = mock(StructureGrowEvent.class);
        List<BlockState> tree = List.of(state(Material.OAK_LOG), state(Material.OAK_LOG),
                state(Material.OAK_LEAVES), state(Material.DIRT));
        when(event.getBlocks()).thenReturn(tree);
        when(event.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        forest.onGrow(event);
        missing(ResourceKind.FOREST, 98);
    }

    @Test
    void everyWayOfHarvestingCropsWearsSoil() {
        breakBlock(block(1, Material.WHEAT), player);
        missing(ResourceKind.SOIL, 1);

        BlockFromToEvent flow = mock(BlockFromToEvent.class);
        Block water = block(2, Material.WATER);
        Block washed = block(3, Material.WHEAT);
        when(flow.getBlock()).thenReturn(water);
        when(flow.getToBlock()).thenReturn(washed);
        nature.onFlow(flow);
        missing(ResourceKind.SOIL, 2);

        EntityChangeBlockEvent villager = mock(EntityChangeBlockEvent.class);
        when(villager.getBlock()).thenReturn(washed);
        when(villager.getTo()).thenReturn(Material.AIR);
        nature.onEntityHarvest(villager);
        missing(ResourceKind.SOIL, 3);

        BlockPistonExtendEvent piston = mock(BlockPistonExtendEvent.class);
        when(piston.getBlocks()).thenReturn(List.of(washed, water));
        nature.onPiston(piston);
        missing(ResourceKind.SOIL, 4);

        fake.unripe.add(new FakeWorld.Pos(3, 70, 5));
        nature.onFlow(flow);
        breakBlock(washed, player);
        missing(ResourceKind.SOIL, 4);
    }

    @Test
    void poorSoilSlowsCropsAndGoodSoilDoesNot() {
        BlockGrowEvent event = mock(BlockGrowEvent.class);
        Block crop = block(1, Material.WHEAT);
        when(event.getBlock()).thenReturn(crop);
        for (int i = 0; i < 50; i++) {
            nature.onCropGrow(event);
        }
        verify(event, never()).setCancelled(anyBoolean());
        harvest(ResourceKind.SOIL, 1500);
        for (int i = 0; i < 50; i++) {
            nature.onCropGrow(event);
        }
        verify(event, atLeastOnce()).setCancelled(true);
    }

    private Cow cow() {
        Cow cow = mock(Cow.class);
        when(cow.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        Map<NamespacedKey, Object> stored = new HashMap<>();
        PersistentDataContainer data = mock(PersistentDataContainer.class);
        doAnswer(call -> stored.put(call.getArgument(0), call.getArgument(2)))
                .when(data).set(any(NamespacedKey.class), any(), any());
        when(data.get(any(NamespacedKey.class), any()))
                .thenAnswer(call -> stored.get(call.<NamespacedKey>getArgument(0)));
        when(cow.getPersistentDataContainer()).thenReturn(data);
        return cow;
    }

    @Test
    void killingBreedingAndSpawningMoveWildlife() {
        Cow cow = cow();
        EntityDeathEvent death = mock(EntityDeathEvent.class);
        when(death.getEntity()).thenReturn(cow);
        nature.onDeath(death); // not killed by a player
        missing(ResourceKind.WILDLIFE, 0);
        when(cow.getKiller()).thenReturn(player);
        nature.onDeath(death);
        nature.onDeath(death);
        nature.onDeath(death);
        missing(ResourceKind.WILDLIFE, 3);

        EntityBreedEvent breed = mock(EntityBreedEvent.class);
        when(breed.getEntity()).thenReturn(cow);
        restoration.onBreed(breed);
        missing(ResourceKind.WILDLIFE, 2);
        Wolf pet = mock(Wolf.class);
        when(pet.isTamed()).thenReturn(true);
        when(breed.getEntity()).thenReturn(pet);
        restoration.onBreed(breed);
        missing(ResourceKind.WILDLIFE, 2);

        CreatureSpawnEvent spawn = mock(CreatureSpawnEvent.class);
        when(spawn.getEntity()).thenReturn(cow);
        when(spawn.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        when(spawn.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.CUSTOM);
        nature.onNaturalSpawn(spawn);
        missing(ResourceKind.WILDLIFE, 2);
        when(spawn.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.NATURAL);
        nature.onNaturalSpawn(spawn);
        missing(ResourceKind.WILDLIFE, 1);
    }

    @Test
    void plantingAndFertilizingRestorePlants() {
        harvest(ResourceKind.VEGETATION, 10);
        Block flower = block(1, Material.POPPY);
        place(flower);
        missing(ResourceKind.VEGETATION, 9);
        breakBlock(flower, player);
        missing(ResourceKind.VEGETATION, 10);
        BlockFertilizeEvent event = mock(BlockFertilizeEvent.class);
        List<BlockState> grown = List.of(state(Material.SHORT_GRASS), state(Material.POPPY),
                state(Material.GRASS_BLOCK));
        when(event.getBlock()).thenReturn(flower);
        when(event.getBlocks()).thenReturn(grown);
        restoration.onFertilize(event);
        missing(ResourceKind.VEGETATION, 8);
    }

    /** Bone meal on farmland, as the player's hand would use it. */
    private void boneMeal() {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(Material.BONE_MEAL);
        when(item.subtract()).thenReturn(item);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getClickedBlock()).thenReturn(block(1, Material.FARMLAND));
        when(event.getItem()).thenReturn(item);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getPlayer()).thenReturn(player);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        restoration.onFertilizeSoil(event);
    }

    @Test
    void soilMessagesGoThroughWorldCoreWhenItIsLinked() {
        WorldLink link = mock(WorldLink.class);
        when(fake.plugin.worldLink()).thenReturn(link);
        boneMeal();
        verify(link).showMessage(player, "soil_rich",
                Component.text("The soil here is already rich.", NamedTextColor.GRAY));
        harvest(ResourceKind.SOIL, 100);
        boneMeal();
        verify(link).showMessage(player, "soil_health",
                Component.text("Soil health: 95%", NamedTextColor.GREEN));
        verify(player, never()).sendActionBar(any(Component.class));
    }

    @Test
    void boneMealOnFarmlandRestoresSoilOnlyWhenNeeded() {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(Material.BONE_MEAL);
        when(item.subtract()).thenReturn(item);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        Block farmland = block(1, Material.FARMLAND);
        when(event.getClickedBlock()).thenReturn(farmland);
        when(event.getItem()).thenReturn(item);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getPlayer()).thenReturn(player);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        restoration.onFertilizeSoil(event);
        verify(item, never()).subtract();

        harvest(ResourceKind.SOIL, 100);
        restoration.onFertilizeSoil(event);
        verify(item).subtract();
        missing(ResourceKind.SOIL, 80);
    }

    @Test
    void releasedFishCountAndSoDoBucketedOnes() {
        Cod cod = mock(Cod.class);
        when(cod.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        PlayerBucketEntityEvent take = mock(PlayerBucketEntityEvent.class);
        when(take.getEntity()).thenReturn(cod);
        when(take.getPlayer()).thenReturn(player);
        restoration.onBucketFish(take);
        missing(ResourceKind.FISH, 1);
        PlayerBucketEmptyEvent release = mock(PlayerBucketEmptyEvent.class);
        Block water = block(1, Material.WATER);
        when(release.getBucket()).thenReturn(Material.COD_BUCKET);
        when(release.getBlock()).thenReturn(water);
        when(release.getPlayer()).thenReturn(player);
        restoration.onReleaseFish(release);
        missing(ResourceKind.FISH, 0);
    }

    private PlayerFishEvent bite(ItemStack stack) {
        Item caught = mock(Item.class);
        when(caught.getItemStack()).thenReturn(stack);
        FishHook hook = mock(FishHook.class);
        when(hook.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        PlayerFishEvent event = mock(PlayerFishEvent.class);
        when(event.getState()).thenReturn(PlayerFishEvent.State.CAUGHT_FISH);
        when(event.getCaught()).thenReturn(caught);
        when(event.getHook()).thenReturn(hook);
        when(event.getPlayer()).thenReturn(player);
        return event;
    }

    @Test
    void depletedWaterLosesCatchesAndHealthyWaterGivesExtra() {
        ItemStack stack = mock(ItemStack.class);
        when(stack.getType()).thenReturn(Material.COD);
        when(stack.getAmount()).thenReturn(2);
        when(stack.add()).thenReturn(stack);
        FishingListener fishing = new FishingListener(fake.plugin);
        PlayerFishEvent event = bite(stack);
        for (int i = 0; i < 300; i++) {
            fishing.onCatchAttempt(event);
        }
        verify(stack, atLeastOnce()).add();
        verify(event, never()).setCancelled(anyBoolean());
        fishing.onCatch(event);
        missing(ResourceKind.FISH, 2);
        harvest(ResourceKind.FISH, 1400);
        for (int i = 0; i < 100; i++) {
            fishing.onCatchAttempt(event);
        }
        verify(event, atLeastOnce()).setCancelled(true);
    }

    @Test
    void reservesStopHarvestingUnlessBypassed() {
        fake.conservation.setReserve(fake.region, true);
        ReserveListener reserve = new ReserveListener(fake.plugin);
        BlockBreakEvent event = mock(BlockBreakEvent.class);
        Block log = block(1, Material.OAK_LOG);
        when(event.getBlock()).thenReturn(log);
        when(event.getPlayer()).thenReturn(player);
        reserve.onBreak(event);
        verify(event).setCancelled(true);
        when(player.hasPermission("ecosystem.reserve.bypass")).thenReturn(true);
        BlockBreakEvent allowed = mock(BlockBreakEvent.class);
        when(allowed.getBlock()).thenReturn(log);
        when(allowed.getPlayer()).thenReturn(player);
        reserve.onBreak(allowed);
        verify(allowed, never()).setCancelled(anyBoolean());
    }

    private boolean reserveStops(Entity damager) {
        Cow cow = mock(Cow.class);
        when(cow.getLocation()).thenReturn(fake.block(1, 70, 5).getLocation());
        EntityDamageByEntityEvent event = mock(EntityDamageByEntityEvent.class);
        when(event.getEntity()).thenReturn(cow);
        when(event.getDamager()).thenReturn(damager);
        new ReserveListener(fake.plugin).onDamage(event);
        return mockingDetails(event).getInvocations().stream()
                .anyMatch(call -> call.getMethod().getName().equals("setCancelled"));
    }

    @Test
    void reservesAlsoStopArrowsPetsAndTnt() {
        fake.conservation.setReserve(fake.region, true);
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(player);
        Wolf pet = mock(Wolf.class);
        when(pet.getOwner()).thenReturn(player);
        TNTPrimed tnt = mock(TNTPrimed.class);
        fake.attackers.blame(tnt, player);

        assertTrue(reserveStops(player));
        assertTrue(reserveStops(arrow));
        assertTrue(reserveStops(pet));
        assertTrue(reserveStops(tnt));
        assertFalse(reserveStops(mock(Wolf.class)), "a wild wolf");
    }

    @Test
    void playersCanTakeDownTheirOwnBlocksInAReserve() {
        fake.conservation.setReserve(fake.region, true);
        Block built = block(1, Material.OAK_LOG);
        place(built);
        BlockBreakEvent event = mock(BlockBreakEvent.class);
        when(event.getBlock()).thenReturn(built);
        when(event.getPlayer()).thenReturn(player);
        new ReserveListener(fake.plugin).onBreak(event);
        verify(event, never()).setCancelled(anyBoolean());
    }

    @Test
    void scarceWildlifeLosesSpawnsWithoutCountingThem() {
        harvest(ResourceKind.WILDLIFE, 1500);
        CreatureSpawnEvent spawn = mock(CreatureSpawnEvent.class);
        Cow cow = cow();
        when(spawn.getEntity()).thenReturn(cow);
        when(spawn.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        when(spawn.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.NATURAL);
        nature.onSpawnAttempt(spawn);
        verify(spawn).setCancelled(true);
        missing(ResourceKind.WILDLIFE, 1500);
    }

    private Contribution total(ResourceKind kind) {
        return fake.contributions.total(player.getUniqueId(), kind);
    }

    @Test
    void harvestsAndNeededRepairsAreCredited() {
        Block flower = block(1, Material.POPPY);
        place(flower); // nothing is missing in an untouched region
        assertEquals(Contribution.NONE, total(ResourceKind.VEGETATION));
        breakBlock(flower, player);
        place(flower);
        place(flower); // full again after the first
        assertEquals(new Contribution(1, 1), total(ResourceKind.VEGETATION));
        Player creative = fake.player(GameMode.CREATIVE);
        breakBlock(flower, creative);
        assertEquals(Contribution.NONE,
                fake.contributions.total(creative.getUniqueId(), ResourceKind.VEGETATION));
    }

    private void grow(int x, Player fertilizer) {
        StructureGrowEvent event = mock(StructureGrowEvent.class);
        List<BlockState> tree = List.of(state(Material.OAK_LOG), state(Material.OAK_LOG));
        when(event.getBlocks()).thenReturn(tree);
        when(event.getLocation()).thenReturn(new Location(fake.world, x, 70, 5));
        when(event.getPlayer()).thenReturn(fertilizer);
        forest.onGrow(event);
    }

    @Test
    void treesAreCreditedToWhoeverPlantedThem() {
        harvest(ResourceKind.FOREST, 100);
        place(block(1, Material.OAK_SAPLING));
        Player helper = fake.player(GameMode.SURVIVAL);
        grow(1, helper);
        assertEquals(2, total(ResourceKind.FOREST).restored());
        grow(1, null); // credited once
        assertEquals(2, total(ResourceKind.FOREST).restored());

        Block broken = block(2, Material.OAK_SAPLING);
        place(broken);
        breakBlock(broken, player);
        grow(2, helper);
        assertEquals(2, total(ResourceKind.FOREST).restored());
        assertEquals(2, fake.contributions.total(
                helper.getUniqueId(), ResourceKind.FOREST).restored());
    }

    @Test
    void aSaplingLostWithoutAPlayerIsNotCreditedLater() {
        harvest(ResourceKind.FOREST, 100);
        Block blownUp = block(1, Material.OAK_SAPLING);
        place(blownUp);
        EntityExplodeEvent blast = mock(EntityExplodeEvent.class);
        when(blast.blockList()).thenReturn(List.of(blownUp));
        when(blast.getExplosionResult()).thenReturn(ExplosionResult.DESTROY);
        forest.onEntityExplode(blast);
        grow(1, null);

        Block dugOut = block(3, Material.OAK_SAPLING);
        place(dugOut);
        BlockDestroyEvent popped = mock(BlockDestroyEvent.class);
        when(popped.getBlock()).thenReturn(dugOut);
        forest.onDestroy(popped);
        grow(3, null);

        // Replaced by a sapling whose planter is not tracked.
        Block replaced = block(2, Material.OAK_SAPLING);
        place(replaced);
        BlockPlaceEvent event = mock(BlockPlaceEvent.class);
        Player builder = fake.player(GameMode.CREATIVE);
        when(event.getBlockPlaced()).thenReturn(replaced);
        when(event.getPlayer()).thenReturn(builder);
        forest.onPlace(event);
        grow(2, null);
        assertEquals(Contribution.NONE, total(ResourceKind.FOREST));
    }

    /** Otherwise placing ore in an old chunk and mining one block would multiply it. */
    @Test
    void oreAPlayerPlacedIsNotCountedAsOriginal() {
        OreService ores = new OreService(new OreSettings(true, true, true,
                OreSettings.Placement.RANDOM, 60, 8,
                Map.of(OreType.COAL, new OreSettings.Limit(0.5, 0, 192))), 8);
        when(fake.plugin.ores()).thenReturn(ores);
        when(fake.plugin.isEnabled()).thenReturn(true);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        List<Runnable> nextTick = new ArrayList<>();
        when(scheduler.runTaskAsynchronously(any(), any(Runnable.class))).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        when(scheduler.runTask(any(), any(Runnable.class))).thenAnswer(call -> {
            nextTick.add(call.getArgument(1));
            return null;
        });
        when(fake.plugin.getServer().getScheduler()).thenReturn(scheduler);
        ChunkRef chunk = new ChunkRef(fake.region.world(), 0, 0);

        Block placed = block(1, Material.COAL_ORE);
        place(placed);
        place(block(2, Material.COAL_ORE));
        breakBlock(placed, player);
        fake.set(1, 70, 5, Material.AIR);
        assertFalse(ores.isCounted(chunk), "mining placed ore says nothing about the chunk");

        breakBlock(block(3, Material.COAL_ORE), player);
        nextTick.forEach(Runnable::run);
        assertTrue(ores.isCounted(chunk));
        assertEquals(1, ores.state(fake.region, OreType.COAL).original());
        assertEquals(0, ores.state(fake.region, OreType.COAL).remaining());
    }

    @Test
    void nothingIsCountedWhenContributionsAreOff() {
        when(fake.plugin.playerSettings()).thenReturn(new PlayerSettings(false, true));
        breakBlock(block(1, Material.OAK_LOG), player);
        missing(ResourceKind.FOREST, 1);
        assertEquals(Contribution.NONE, total(ResourceKind.FOREST));
    }

    private Cow breed() {
        Cow calf = cow();
        EntityBreedEvent event = mock(EntityBreedEvent.class);
        when(event.getEntity()).thenReturn(calf);
        when(event.getBreeder()).thenReturn(player);
        restoration.onBreed(event);
        return calf;
    }

    private void die(Cow cow, Player killer) {
        EntityDeathEvent event = mock(EntityDeathEvent.class);
        when(event.getEntity()).thenReturn(cow);
        when(cow.getKiller()).thenReturn(killer);
        nature.onDeath(event);
    }

    @Test
    void anAutomaticFarmNeitherRestoresWildlifeNorScores() {
        harvest(ResourceKind.WILDLIFE, 10);
        Cow calf = breed();
        missing(ResourceKind.WILDLIFE, 9);
        assertEquals(new Contribution(0, 1), total(ResourceKind.WILDLIFE));
        die(calf, null);
        missing(ResourceKind.WILDLIFE, 10);
        assertEquals(new Contribution(0, 0), total(ResourceKind.WILDLIFE));
    }

    @Test
    void ranchingByHandBreaksEvenAndOtherDeathsCostNothing() {
        harvest(ResourceKind.WILDLIFE, 10);
        die(breed(), player);
        missing(ResourceKind.WILDLIFE, 10);
        assertEquals(new Contribution(1, 1), total(ResourceKind.WILDLIFE));
        die(cow(), null); // wild
        missing(ResourceKind.WILDLIFE, 10);
    }

    @Test
    void breedingInAFullRegionIsNotTakenBack() {
        Cow calf = breed();
        die(calf, null);
        missing(ResourceKind.WILDLIFE, 0);
    }

    @Test
    void harvestingCountsAgainstHelpWithAnObjective() {
        fake.conservation.startAutomatic(fake.region, ResourceKind.VEGETATION, 0.6, 0, 0);
        harvest(ResourceKind.VEGETATION, 100);
        Block flower = block(1, Material.POPPY);
        place(flower);
        assertEquals(1, fake.helpers.helpers(fake.region, ResourceKind.VEGETATION).size());
        breakBlock(flower, player);
        assertTrue(fake.helpers.helpers(fake.region, ResourceKind.VEGETATION).isEmpty());
    }

    /** A tadpole bucket cannot be released as fish, so taking one must not cost any. */
    @Test
    void tadpolesAreNotFish() {
        org.bukkit.entity.Tadpole tadpole = mock(org.bukkit.entity.Tadpole.class);
        when(tadpole.getLocation()).thenReturn(new Location(fake.world, 5, 65, 5));
        PlayerBucketEntityEvent take = mock(PlayerBucketEntityEvent.class);
        when(take.getEntity()).thenReturn(tadpole);
        when(take.getPlayer()).thenReturn(player);
        restoration.onBucketFish(take);
        missing(ResourceKind.FISH, 0);
    }
}
