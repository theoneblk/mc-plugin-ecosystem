package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.domain.Trend;

import java.util.List;

/**
 * Read-only dashboard values for one resource in one region. All numbers are
 * simulated estimates, not counts of real blocks or entities.
 *
 * @param tracked false if nothing has ever been recorded here (pristine, shown at capacity)
 * @param history recent health fractions, oldest first, ending with the current value
 */
public record ResourceView(
        ResourceKind kind,
        double quantity,
        double capacity,
        double fraction,
        Status status,
        Trend trend,
        boolean recovering,
        double recentConsumption,
        double totalConsumed,
        List<Double> history,
        boolean tracked
) {
}
