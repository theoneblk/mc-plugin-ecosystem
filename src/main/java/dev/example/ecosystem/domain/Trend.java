package dev.example.ecosystem.domain;

public enum Trend {
    RISING("rising", "\u25B2"),
    STABLE("stable", "\u25AC"),
    FALLING("falling", "\u25BC"),
    UNKNOWN("not enough data", "?");

    private final String label;
    private final String symbol;

    Trend(String label, String symbol) {
        this.label = label;
        this.symbol = symbol;
    }

    public String label() {
        return label;
    }

    public String symbol() {
        return symbol;
    }
}
