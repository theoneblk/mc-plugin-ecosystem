package dev.example.ecosystem.command;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.service.ContributionService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContributionReportTest {

    private final Map<ResourceKind, ResourceParams> resources = EcosystemSettings.defaults().resources();
    private final ContributionService service = new ContributionService();
    private final UUID alex = UUID.randomUUID();

    private static List<String> text(List<Component> lines) {
        return lines.stream().map(line -> ((TextComponent) line).content()).toList();
    }

    @Test
    void personalReportSaysSoWhenThereIsNothingYet() {
        List<String> lines = text(ContributionReport.personal(service, alex, resources));
        assertEquals("Your contributions", lines.get(0));
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).startsWith("Nothing yet."));
    }

    @Test
    void personalReportListsTotalsAndRoundsToWholeUnits() {
        service.restored(alex, ResourceKind.FISH, 3.4);
        service.harvested(alex, ResourceKind.FISH, 1.2);
        List<String> lines = text(ContributionReport.personal(service, alex, resources));
        assertTrue(lines.contains(ResourceKind.FISH.displayName() + ": restored 3 \u00B7 harvested 1"),
                lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("Total: ") && line.endsWith(" points")),
                lines.toString());
    }

    @Test
    void topReportSaysSoWhenNobodyHasRestoredMoreThanTheyHarvested() {
        List<String> lines = text(ContributionReport.top(service, resources, player -> "Alex"));
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).startsWith("Nobody has restored"), lines.toString());
    }

    @Test
    void topReportNumbersStandingsWithSignedPoints() {
        service.restored(alex, ResourceKind.FISH, 20); // 10 points of a 200-unit region
        List<String> lines = text(ContributionReport.top(service, resources, player -> "Alex"));
        assertTrue(lines.contains("1. Alex +10.0"), lines.toString());
    }
}
