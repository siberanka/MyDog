package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerNametagInheritanceSettingsTest {
    @Test
    void addsSafeDefaultsAndDoesNotCreateARepairLoop() {
        YamlConfiguration config = new YamlConfiguration();

        OwnerNametagInheritanceSettings.Result result = OwnerNametagInheritanceSettings.load(config);

        assertTrue(result.settings().enabled());
        assertFalse(result.settings().applyToAllTamedPets());
        assertTrue(result.repaired());
        result.settings().write(config);
        assertFalse(OwnerNametagInheritanceSettings.load(config).repaired());
    }

    @Test
    void acceptsAnExplicitAllPetsScope() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(OwnerNametagInheritanceSettings.PATH, true);
        config.set(OwnerNametagInheritanceSettings.ALL_PETS_PATH, true);

        OwnerNametagInheritanceSettings.Result result = OwnerNametagInheritanceSettings.load(config);

        assertTrue(result.settings().enabled());
        assertTrue(result.settings().applyToAllTamedPets());
        assertFalse(result.repaired());
    }

    @Test
    void repairsWrongTypesToSafeDefaults() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(OwnerNametagInheritanceSettings.PATH, "evet");
        config.set(OwnerNametagInheritanceSettings.ALL_PETS_PATH, 1);

        OwnerNametagInheritanceSettings.Result result = OwnerNametagInheritanceSettings.load(config);

        assertTrue(result.settings().enabled());
        assertFalse(result.settings().applyToAllTamedPets());
        assertTrue(result.repaired());
        result.settings().write(config);
        assertFalse(OwnerNametagInheritanceSettings.load(config).repaired());
    }
}
