package dev.example.ecosystem.domain;

/** One point of trend history. Capacity is stored so history survives retuning. */
public record ResourceSample(long timestamp, double quantity, double capacity) {

    public double fraction() {
        return capacity <= 0 ? 0.0 : quantity / capacity;
    }
}
