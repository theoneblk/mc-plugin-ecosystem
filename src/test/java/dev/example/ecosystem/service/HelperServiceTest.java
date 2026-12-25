package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.ExtraData;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HelperServiceTest {

    private final RegionKey region = new RegionKey(UUID.randomUUID(), 0, 0);
    private final UUID alex = UUID.randomUUID();

    @Test
    void helpAndRewardsSurviveAFailedWriteAndARestart() {
        HelperService service = new HelperService();
        service.helped(region, ResourceKind.FISH, alex, 3);
        service.owe(alex, ResourceKind.SOIL);
        service.owe(alex, ResourceKind.SOIL);
        ExtraData failed = ExtraData.empty();
        service.drain(failed);
        service.requeue(failed);
        ExtraData saved = ExtraData.empty();
        service.drain(saved);

        HelperService loaded = new HelperService();
        loaded.restore(saved);
        assertEquals(Set.of(alex), loaded.helpers(region, ResourceKind.FISH));
        assertEquals(Map.of(ResourceKind.SOIL, 2), loaded.takeOwed(alex));
        assertTrue(loaded.takeOwed(alex).isEmpty());
        loaded.clear(region, ResourceKind.FISH);
        ExtraData removal = ExtraData.empty();
        loaded.drain(removal);
        assertNull(removal.goalHelp().get(0).units());
        assertEquals(0, removal.owedRewards().get(0).count());
    }
}
