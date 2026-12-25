package dev.example.ecosystem.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StatusHeadingTest {

    @Test
    void namesTheRegionWhenWorldCoreKnowsIt() {
        assertEquals("Ecosystem \u2014 Ashen Downs, region (3, -2)",
                EcosystemCommand.statusHeading("Ashen Downs", 3, -2));
    }

    @Test
    void keepsTheCoordinatesOnlyWithoutAName() {
        assertEquals("Ecosystem \u2014 region (3, -2)", EcosystemCommand.statusHeading(null, 3, -2));
    }
}
