package dev.example.ecosystem.domain;

import java.util.List;

/**
 * What meeting conservation objectives gives.
 *
 * @param recoveryBonus  growth multiplier in a region while all its objectives are met
 * @param helpersOnly    reward the players who helped, rather than whoever is present
 * @param experience     experience points for each rewarded player
 * @param commands       console commands run per such player; {@code {player}} is their name
 * @param cooldownHours  hours before the same objective can pay out again
 * @param automatic      whether depleted regions get an objective by themselves
 * @param automaticTarget health fraction such an objective asks for
 */
public record ObjectiveRewards(
        boolean enabled,
        double recoveryBonus,
        boolean helpersOnly,
        int experience,
        List<String> commands,
        double cooldownHours,
        boolean automatic,
        double automaticTarget
) {

    public ObjectiveRewards {
        if (!(recoveryBonus >= 1 && recoveryBonus <= 10)) {
            throw new IllegalArgumentException("recovery-bonus must be between 1 and 10");
        }
        if (experience < 0) {
            throw new IllegalArgumentException("experience must be 0 or more");
        }
        if (!(cooldownHours >= 0)) {
            throw new IllegalArgumentException("cooldown-hours must be 0 or more");
        }
        if (!(automaticTarget > 0 && automaticTarget <= 1)) {
            throw new IllegalArgumentException(
                    "automatic.target-percent must be more than 0 and at most 100");
        }
        commands = List.copyOf(commands);
    }

    public long cooldownMillis() {
        return (long) (cooldownHours * 3_600_000L);
    }
}
