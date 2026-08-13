package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DogManagerTest {
    @Test
    void purgeDeadRecordsRemovesCurrentAndLegacyDeathMarkers() {
        YamlConfiguration configuration = new YamlConfiguration();
        String live = UUID.randomUUID().toString();
        String dead = UUID.randomUUID().toString();
        String legacyDead = UUID.randomUUID().toString();
        configuration.set(live + ".Owner", UUID.randomUUID().toString());
        configuration.set(live + ".Dead", false);
        configuration.set(dead + ".Dead", true);
        configuration.set(legacyDead + ".isDead", true);

        int removed = DogManager.purgeDeadRecords(configuration);

        assertEquals(2, removed);
        assertTrue(configuration.isConfigurationSection(live));
        assertFalse(configuration.contains(dead));
        assertFalse(configuration.contains(legacyDead));
    }
}
