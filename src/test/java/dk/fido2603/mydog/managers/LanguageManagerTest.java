package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.utils.MessageUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LanguageManagerTest {
    @Test
    void rendersComponentsSafelyWithoutReprocessingTheirPlaceholderText() {
        Component rendered = LanguageManager.render("&aBaşlık {name} &e{count}", Map.of(
                "name", Component.text("{count}", NamedTextColor.RED),
                "count", Component.text("4")));

        assertEquals("Başlık {count} 4", MessageUtils.plain(rendered));
        String legacy = LegacyComponentSerializer.legacyAmpersand().serialize(rendered);
        assertTrue(legacy.contains("&c{count}"), legacy);
        assertTrue(legacy.endsWith("&e4"), legacy);
    }

    @Test
    void extractsConvertsAndRemovesLegacyConfigMessages() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("PlayerInteraction.LevelUpString", "{dogNameColor}{dogName} seviye atladı");
        config.set("PlayerInteraction.DeadDogString", "{dogName} öldü{deadDogLevelString}");
        config.set("PlayerInteraction.NewDogString", 42);

        assertTrue(LanguageManager.legacyPathsPresent(config));
        Map<String, String> migrated = LanguageManager.legacyValues(config);
        assertEquals("{dogName} seviye atladı", migrated.get("pet.level-up"));
        assertEquals("{dogName} öldü{deadDogLevel}", migrated.get("pet.dead"));
        assertFalse(migrated.containsKey("pet.new"));

        LanguageManager.removeLegacyPaths(config);
        assertFalse(LanguageManager.legacyPathsPresent(config));
    }
}
