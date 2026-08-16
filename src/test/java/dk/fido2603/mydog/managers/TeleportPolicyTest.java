package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TeleportPolicyTest {
    @Test
    void blocksConfiguredWorldsAndInclusiveCuboids() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(TeleportPolicy.WORLDS_PATH, List.of("world_nether"));
        config.set(TeleportPolicy.REGIONS_PATH + ".spawn.World", "world");
        config.set(TeleportPolicy.REGIONS_PATH + ".spawn.Min", List.of(-10, -64, -20));
        config.set(TeleportPolicy.REGIONS_PATH + ".spawn.Max", List.of(10, 320, 20));

        TeleportPolicy.Result result = TeleportPolicy.load(config);

        assertFalse(result.repaired());
        assertTrue(result.policy().blocksWorld("WORLD_NETHER"));
        assertFalse(result.policy().blocksWorld("world"));
        assertTrue(result.policy().blocks("WORLD_NETHER", 0, 64, 0));
        assertTrue(result.policy().blocks("world", -10, -64, 20));
        assertFalse(result.policy().blocks("world", 11, 64, 0));
    }

    @Test
    void malformedRegionsAreRemovedAndReportedForOneTimeRepair() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(TeleportPolicy.REGIONS_PATH, Map.of("bozuk", Map.of(
                "World", "world", "Min", List.of(0, 0), "Max", List.of(1, 1, 1))));

        TeleportPolicy.Result result = TeleportPolicy.load(config);

        assertTrue(result.repaired());
        assertFalse(result.policy().blocks("world", 0, 0, 0));
        result.policy().write(config);
        assertEquals(Map.of(), config.get(TeleportPolicy.REGIONS_PATH));
    }
}
