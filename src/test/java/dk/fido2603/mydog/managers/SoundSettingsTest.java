package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundSettingsTest {
    private static final Set<String> VANILLA_SOUNDS = Set.of(
            "minecraft:entity.wolf.ambient",
            "minecraft:block.note_block.pling",
            "minecraft:entity.player.levelup"
    );

    @Test
    void repairsRemovedLegacyHowlSound() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(SoundSettings.PATH, "ENTITY_WOLF_HOWL");

        SoundSettings.Result result = SoundSettings.load(config, VANILLA_SOUNDS);

        assertEquals(SoundSettings.DEFAULT_SOUND, result.soundKey());
        assertTrue(result.repaired());
    }

    @Test
    void resolvesLegacyEnumWithoutGuessingUnderscoreBoundaries() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(SoundSettings.PATH, "BLOCK_NOTE_BLOCK_PLING");

        SoundSettings.Result result = SoundSettings.load(config, VANILLA_SOUNDS);

        assertEquals("minecraft:block.note_block.pling", result.soundKey());
        assertTrue(result.repaired());
    }

    @Test
    void preservesLegacyDotPathCompatibility() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(SoundSettings.PATH, "block.note_block.pling");

        SoundSettings.Result result = SoundSettings.load(config, VANILLA_SOUNDS);

        assertEquals("minecraft:block.note_block.pling", result.soundKey());
        assertTrue(result.repaired());
    }

    @Test
    void preservesCustomNamespacedResourcePackSound() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(SoundSettings.PATH, "sunucum:kopek/seviye");

        SoundSettings.Result result = SoundSettings.load(config, VANILLA_SOUNDS);

        assertEquals("sunucum:kopek/seviye", result.soundKey());
        assertFalse(result.repaired());
    }

    @Test
    void repairsMissingMalformedAndUnknownVanillaSounds() {
        for (Object invalid : new Object[]{null, "", "minecraft:olmayan.ses", 42}) {
            YamlConfiguration config = new YamlConfiguration();
            if (invalid != null) config.set(SoundSettings.PATH, invalid);

            SoundSettings.Result result = SoundSettings.load(config, VANILLA_SOUNDS);

            assertEquals(SoundSettings.DEFAULT_SOUND, result.soundKey());
            assertTrue(result.repaired());
        }
    }

    @Test
    void keepsCanonicalVanillaSoundWithoutRepair() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(SoundSettings.PATH, SoundSettings.DEFAULT_SOUND);

        SoundSettings.Result result = SoundSettings.load(config, VANILLA_SOUNDS);

        assertEquals(SoundSettings.DEFAULT_SOUND, result.soundKey());
        assertFalse(result.repaired());
    }

    @Test
    void fallbackDoesNotCreateRepairLoopWhenForkRegistryIsIncomplete() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(SoundSettings.PATH, SoundSettings.DEFAULT_SOUND);

        SoundSettings.Result result = SoundSettings.load(config, Set.of());

        assertEquals(SoundSettings.DEFAULT_SOUND, result.soundKey());
        assertFalse(result.repaired());
    }
}
