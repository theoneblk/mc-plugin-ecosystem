package dev.example.ecosystem.domain;

import java.util.List;

/** Small text renderers for the dashboard. */
public final class TextCharts {

    private static final char[] LEVELS = {
            '\u2581', '\u2582', '\u2583', '\u2584', '\u2585', '\u2586', '\u2587', '\u2588'
    };

    private TextCharts() {
    }

    /** Fixed-width bar, e.g. {@code ████░░░░░░} for 0.4 at width 10. */
    public static String bar(double fraction, int width) {
        int filled = (int) Math.round(clamp(fraction) * width);
        StringBuilder out = new StringBuilder(width);
        for (int i = 0; i < width; i++) {
            out.append(i < filled ? '\u2588' : '\u2591');
        }
        return out.toString();
    }

    /** One character per value; values are health fractions clamped to [0, 1]. */
    public static String sparkline(List<Double> fractions) {
        StringBuilder out = new StringBuilder(fractions.size());
        for (double value : fractions) {
            int index = (int) Math.round(clamp(value) * (LEVELS.length - 1));
            out.append(LEVELS[index]);
        }
        return out.toString();
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
