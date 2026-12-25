package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.ExtraData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContributionServiceTest {

    private final ContributionService service = new ContributionService();
    private final UUID alex = UUID.randomUUID();
    private final UUID sam = UUID.randomUUID();
    private final BlockPos pos = new BlockPos(UUID.randomUUID(), 1, 2, 3);

    @Test
    void ranksByNetShareOfARegion() {
        service.restored(alex, ResourceKind.FISH, 20); // 10% of 200
        service.restored(sam, ResourceKind.FOREST, 75); // 5% of 1500
        service.harvested(UUID.randomUUID(), ResourceKind.FISH, 5);
        var resources = EcosystemSettings.defaults().resources();
        List<ContributionService.Standing> top = service.top(resources, 10);
        assertEquals(List.of(alex, sam),
                top.stream().map(ContributionService.Standing::player).toList());
        assertEquals(10, top.get(0).points(), 1e-9);
        assertEquals(1, service.top(resources, 1).size());
        service.harvested(alex, ResourceKind.FISH, 20);
        assertEquals(1, service.top(resources, 10).size());
    }

    @Test
    void changesAreSavedOnceAndSurviveAFailedWrite() {
        service.restored(alex, ResourceKind.SOIL, 3);
        service.saplingPlanted(pos, alex);
        ExtraData failed = ExtraData.empty();
        service.drain(failed);
        ExtraData nothing = ExtraData.empty();
        service.drain(nothing);
        assertTrue(nothing.isEmpty());

        service.restored(alex, ResourceKind.SOIL, 1);
        service.requeue(failed);
        ExtraData retry = ExtraData.empty();
        service.drain(retry);
        ContributionService loaded = new ContributionService();
        loaded.restore(retry);
        assertEquals(new Contribution(0, 4), loaded.total(alex, ResourceKind.SOIL));
        assertEquals(alex, loaded.takeSaplings(List.of(pos)));
        assertNull(loaded.takeSaplings(List.of(pos)));
        ExtraData removal = ExtraData.empty();
        loaded.drain(removal);
        assertEquals(List.of(new ExtraData.Sapling(pos, null)), removal.saplings());
    }
}
