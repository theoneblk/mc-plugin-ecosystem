package dev.example.ecosystem.domain;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldPoliciesTest {

    private static final List<String> BIOMES = List.of("plains", "dark_forest", "pale_garden",
            "birch_forest", "savanna", "cherry_grove", "jungle", "snowy_taiga", "snowy_plains",
            "mangrove_swamp", "forest", "wooded_badlands", "windswept_hills", "swamp", "meadow");

    @Test
    void speciesThatNeedItArePlantedTwoByTwo() {
        assertEquals(new TreePolicy.Tree("DARK_OAK_SAPLING", 2),
                TreePolicy.forBiome("dark_forest").orElseThrow());
        assertEquals(2, TreePolicy.forBiome("pale_garden").orElseThrow().width());
        assertEquals(1, TreePolicy.forBiome("forest").orElseThrow().width());
    }

    @Test
    void treelessBiomesGetNoTrees() {
        for (String biome : List.of("desert", "badlands", "deep_ocean", "frozen_river",
                "snowy_beach", "stony_shore", "jagged_peaks", "mushroom_fields",
                "crimson_forest", "nether_wastes", "the_end", "end_highlands")) {
            assertTrue(TreePolicy.forBiome(biome).isEmpty(), biome);
        }
    }

    @Test
    void everyNameIsReal() {
        for (String biome : BIOMES) {
            assertDoesNotThrow(() -> Material.valueOf(
                    TreePolicy.forBiome(biome).orElseThrow().sapling()), biome);
            HerdPolicy.species(biome).forEach(name ->
                    assertDoesNotThrow(() -> EntityType.valueOf(name), name));
        }
    }

    @Test
    void herdsFollowWorldCoresBiomeGroups() {
        assertEquals(List.of("COW", "SHEEP", "PIG", "CHICKEN"), HerdPolicy.species("meadow"));
        assertEquals(List.of("SHEEP", "RABBIT", "FOX"), HerdPolicy.species("snowy_taiga"));
        assertEquals(List.of("RABBIT"), HerdPolicy.species("snowy_plains"));
        assertEquals(List.of(), HerdPolicy.species("crimson_forest"));
    }

    @Test
    void herdsReturnOnlyWhileRecovering() {
        assertFalse(HerdPolicy.shouldReturn(0.49, 0.5));
        assertTrue(HerdPolicy.shouldReturn(0.5, 0.5));
        assertFalse(HerdPolicy.shouldReturn(1.0, 0.5));
    }

    @Test
    void barePatchesFollowHealth() {
        assertEquals(0, GroundPolicy.barePatches(0.5, 0.5, 200));
        assertEquals(100, GroundPolicy.barePatches(0.25, 0.5, 200));
        assertEquals(200, GroundPolicy.barePatches(0, 0.5, 200));
    }

    @Test
    void alertsAreGrammatical() {
        assertEquals("The plants here are struggling.",
                ResourceText.alert(ResourceKind.VEGETATION, true));
        assertEquals("The soil here is recovering.", ResourceText.alert(ResourceKind.SOIL, false));
    }
}
