package dev.example.ecosystem.domain;

import java.util.Locale;
import java.util.Optional;

/** Resource categories Ecosystem simulates. Values are abstract quantities. */
public enum ResourceKind {
    FISH("fish", "Fish"),
    FOREST("forest", "Forest"),
    WILDLIFE("wildlife", "Wildlife"),
    VEGETATION("vegetation", "Plants"),
    SOIL("soil", "Soil");

    private final String id;
    private final String displayName;

    ResourceKind(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** Stable identifier used in config keys, commands and storage. */
    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static Optional<ResourceKind> fromId(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String wanted = raw.trim().toLowerCase(Locale.ROOT);
        for (ResourceKind kind : values()) {
            if (kind.id.equals(wanted)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }
}
