package dev.example.ecosystem.domain;

/**
 * What Ecosystem records about and tells individual players.
 *
 * @param contributionsEnabled whether harvests and restorations are counted per player
 * @param noticesEnabled whether the entry line about struggling regions is part of WorldCore's
 *     entry message
 */
public record PlayerSettings(
        boolean contributionsEnabled,
        boolean noticesEnabled
) {
}
