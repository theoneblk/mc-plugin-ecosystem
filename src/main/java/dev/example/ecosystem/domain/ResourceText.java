package dev.example.ecosystem.domain;

/** Player-facing sentences about a resource. */
public final class ResourceText {

    private ResourceText() {
    }

    /** Alert shown when a region's status gets worse or better. */
    public static String alert(ResourceKind kind, boolean worse) {
        String subject = switch (kind) {
            case FISH -> "The fish here are";
            case FOREST -> "The forest here is";
            case WILDLIFE -> "The wildlife here is";
            case VEGETATION -> "The plants here are";
            case SOIL -> "The soil here is";
        };
        return subject + (worse ? " struggling." : " recovering.");
    }

    /** What a player can do to help a resource recover. */
    public static String restoreHint(ResourceKind kind) {
        return switch (kind) {
            case FISH -> "release bucketed fish, or fish elsewhere for a while";
            case FOREST -> "plant saplings and let them grow";
            case WILDLIFE -> "breed animals, or hunt elsewhere for a while";
            case VEGETATION -> "use bone meal on grass, or plant flowers";
            case SOIL -> "use bone meal on bare farmland";
        };
    }
}
