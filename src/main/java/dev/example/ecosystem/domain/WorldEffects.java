package dev.example.ecosystem.domain;

/**
 * Physical changes Ecosystem may make to the world.
 *
 * @param buildDistance    blocks to keep between any change and something built
 * @param treesPerDay      trees planted per region per day
 * @param treeSpacing      blocks to keep free of saplings and logs around a new tree
 * @param maxBarePatches   grass blocks per region that may turn to coarse dirt
 * @param herdsPerDay      herds returning per region per day
 * @param fishBonusAbove   fish health from which catches can be doubled
 * @param fishBonusChance  chance of that per catch
 */
public record WorldEffects(
        int buildDistance,
        boolean treesEnabled,
        int treesPerDay,
        int treeSpacing,
        boolean cropsEnabled,
        boolean groundEnabled,
        int maxBarePatches,
        boolean herdsEnabled,
        int herdsPerDay,
        double fishBonusAbove,
        double fishBonusChance
) {

    public WorldEffects {
        require(buildDistance >= 0 && buildDistance <= 16, "build-distance must be 0 to 16");
        require(treesPerDay >= 0, "trees.per-region-per-day must be 0 or more");
        require(treeSpacing >= 1 && treeSpacing <= 16, "trees.spacing must be 1 to 16");
        require(maxBarePatches >= 0, "ground-cover.max-bare-patches must be 0 or more");
        require(herdsPerDay >= 0, "herds.per-region-per-day must be 0 or more");
        require(fishBonusAbove >= 0 && fishBonusAbove <= 1,
                "healthy-fishing.above must be between 0 and 1");
        require(fishBonusChance >= 0 && fishBonusChance <= 1,
                "healthy-fishing.bonus-chance must be between 0 and 1");
    }

    /** Mirrors the bundled config.yml, except that crop replanting is off. */
    public static WorldEffects defaults() {
        return new WorldEffects(8, true, 24, 4, false, true, 200, true, 2, 0.9, 0.1);
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new IllegalArgumentException(message);
        }
    }
}
