package dk.fido2603.mydog.managers;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HealingMaterialSettingsTest {
    @Test
    void missingListEnablesEveryModernVanillaWolfFoodInVanillaOrder() {
        HealingMaterialSettings.Result result = HealingMaterialSettings.load(new YamlConfiguration());

        assertFalse(result.repaired());
        assertEquals(18, result.materials().size());
        assertEquals(Material.BEEF, result.materials().getFirst());
        assertTrue(result.materials().containsAll(List.of(Material.PUFFERFISH, Material.RABBIT_STEW)));
    }

    @Test
    void invalidAndDuplicateMaterialsAreRemovedWithoutReorderingValidEntries() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(HealingMaterialSettings.CONFIG_PATH,
                List.of("cooked_beef", "DIAMOND", "COD", "COOKED_BEEF", 42));

        HealingMaterialSettings.Result result = HealingMaterialSettings.load(config);

        assertTrue(result.repaired());
        assertEquals(List.of(Material.COOKED_BEEF, Material.COD), result.materials());
        HealingMaterialSettings.write(config, result.materials());
        assertEquals(List.of("COOKED_BEEF", "COD"), config.getStringList(HealingMaterialSettings.CONFIG_PATH));
        assertTrue(config.getComments(HealingMaterialSettings.CONFIG_PATH).stream()
                .anyMatch(comment -> comment.contains("RABBIT_STEW")));
    }

    @Test
    void emptyListSafelyDisablesHealingMaterials() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(HealingMaterialSettings.CONFIG_PATH, List.of());

        HealingMaterialSettings.Result result = HealingMaterialSettings.load(config);

        assertFalse(result.repaired());
        assertTrue(result.materials().isEmpty());
    }
}
