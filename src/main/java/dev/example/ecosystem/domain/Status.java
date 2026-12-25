package dev.example.ecosystem.domain;

public enum Status {
    HEALTHY("Healthy"),
    STRAINED("Strained"),
    DEPLETED("Depleted");

    private final String label;

    Status(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
