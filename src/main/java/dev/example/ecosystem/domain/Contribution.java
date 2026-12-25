package dev.example.ecosystem.domain;

/** What one player took from and gave back to one resource, in harvest actions. */
public record Contribution(double harvested, double restored) {

    public static final Contribution NONE = new Contribution(0, 0);

    public Contribution plus(double moreHarvested, double moreRestored) {
        return new Contribution(harvested + moreHarvested, restored + moreRestored);
    }

    /**
     * Net restoration as a percentage of one region's capacity, so resources
     * can be added up. Net, because otherwise planting and picking the same
     * flower over and over would score.
     */
    public double points(ResourceParams params) {
        return 100 * (restored - harvested) * params.harvestCost() / params.capacity();
    }
}
