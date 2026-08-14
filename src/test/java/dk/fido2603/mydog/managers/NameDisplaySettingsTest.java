package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameDisplaySettingsTest {
    @Test
    void defaultsToPermanentVanillaNameDisplay() {
        NameDisplaySettings.Result result = NameDisplaySettings.load(new YamlConfiguration());

        assertEquals(NameDisplaySettings.Mode.KALICI, result.mode());
        assertFalse(result.repaired());
    }

    @Test
    void acceptsAllSupportedModes() {
        for (NameDisplaySettings.Mode mode : NameDisplaySettings.Mode.values()) {
            YamlConfiguration config = new YamlConfiguration();
            config.set(NameDisplaySettings.PATH, mode.name());

            NameDisplaySettings.Result result = NameDisplaySettings.load(config);

            assertEquals(mode, result.mode());
            assertFalse(result.repaired());
        }
    }

    @Test
    void repairsUnknownOrWrongTypedModesWithoutLooping() {
        for (Object invalid : new Object[]{"bilinmeyen", "", 42}) {
            YamlConfiguration config = new YamlConfiguration();
            config.set(NameDisplaySettings.PATH, invalid);

            NameDisplaySettings.Result result = NameDisplaySettings.load(config);

            assertEquals(NameDisplaySettings.Mode.KALICI, result.mode());
            assertTrue(result.repaired());
            NameDisplaySettings.write(config, result.mode());
            assertFalse(NameDisplaySettings.load(config).repaired());
        }
    }

    @Test
    void migratesLegacyHologramModesAndRemovesObsoleteEntries() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(NameDisplaySettings.PATH, "PACKET_EVENTS");
        config.set(NameDisplaySettings.LEGACY_HOVER_PATH, true);
        config.set(NameDisplaySettings.LEGACY_HEIGHT_PATH, 2.5D);

        NameDisplaySettings.Result result = NameDisplaySettings.load(config);

        assertEquals(NameDisplaySettings.Mode.HOVER, result.mode());
        assertTrue(result.repaired());
        NameDisplaySettings.write(config, result.mode());
        assertFalse(config.contains(NameDisplaySettings.LEGACY_HOVER_PATH));
        assertFalse(config.contains(NameDisplaySettings.LEGACY_HEIGHT_PATH));
        assertFalse(NameDisplaySettings.load(config).repaired());
    }
}
