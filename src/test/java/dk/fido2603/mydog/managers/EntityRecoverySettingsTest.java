package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EntityRecoverySettingsTest {
    @Test
    void acceptsValidThrottleSettings() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(EntityRecoverySettings.RATE_PATH, 1.5D);
        config.set(EntityRecoverySettings.PAUSE_PATH, 100);

        EntityRecoverySettings.Result result = EntityRecoverySettings.load(config);

        assertFalse(result.repaired());
        assertEquals(Math.round(1.5D * 1024D * 1024D), result.settings().bytesPerSecond());
        assertEquals(100, result.settings().pauseMillisBetweenRegions());
    }

    @Test
    void repairsMissingOrUnsafeThrottleSettings() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(EntityRecoverySettings.RATE_PATH, Double.NaN);
        config.set(EntityRecoverySettings.PAUSE_PATH, -1);

        EntityRecoverySettings.Result result = EntityRecoverySettings.load(config);

        assertTrue(result.repaired());
        assertEquals(EntityRecoverySettings.DEFAULTS, result.settings());
        result.settings().write(config);
        assertEquals(EntityRecoverySettings.DEFAULT_MIB_PER_SECOND,
                config.getDouble(EntityRecoverySettings.RATE_PATH));
    }
}
