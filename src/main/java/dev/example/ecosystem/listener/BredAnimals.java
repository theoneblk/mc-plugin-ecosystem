package dev.example.ecosystem.listener;

import dev.example.ecosystem.EcosystemPlugin;
import dev.example.ecosystem.domain.ResourceKind;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Animals;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/**
 * Remembers on each bred animal how much wildlife health it was worth. If it
 * dies without a player killing it, that is taken back; otherwise a farm that
 * breeds and slaughters automatically would restore wildlife forever.
 */
final class BredAnimals {

    private static final NamespacedKey UNITS = new NamespacedKey("ecosystem", "bred_units");
    private static final NamespacedKey BREEDER = new NamespacedKey("ecosystem", "bred_by");

    private BredAnimals() {
    }

    /** @param breeder the player to credit, or null */
    static void born(EcosystemPlugin plugin, Animals young, UUID breeder) {
        double units = Tracking.recover(
                plugin, young.getLocation(), ResourceKind.WILDLIFE, 1, breeder);
        if (units <= 0) {
            return; // wildlife was already full, so there is nothing to take back
        }
        PersistentDataContainer data = young.getPersistentDataContainer();
        data.set(UNITS, PersistentDataType.DOUBLE, units);
        if (breeder != null) {
            data.set(BREEDER, PersistentDataType.STRING, breeder.toString());
        }
    }

    /** An animal died and no player killed it. Only bred ones matter. */
    static void lost(EcosystemPlugin plugin, Animals animal) {
        PersistentDataContainer data = animal.getPersistentDataContainer();
        Double units = data.get(UNITS, PersistentDataType.DOUBLE);
        if (units != null) {
            String breeder = data.get(BREEDER, PersistentDataType.STRING);
            Tracking.takeBack(plugin, animal.getLocation(), ResourceKind.WILDLIFE, units,
                    breeder == null ? null : UUID.fromString(breeder));
        }
    }
}
