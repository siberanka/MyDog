package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommandSettingsTest {
    @Test
    void missingCommandSectionUsesDefaultsWithoutWarnings() {
        List<String> warnings = new ArrayList<>();
        CommandSettings settings = CommandSettings.load(new YamlConfiguration(), warnings::add);

        assertEquals("köpek", settings.main());
        assertEquals(CommandSettings.Action.COME_HERE, settings.action("çağır"));
        assertEquals(CommandSettings.Action.HEAL, settings.action("iyileştir"));
        assertEquals(CommandSettings.Action.CALM, settings.action("sakinleştir"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void loadsTurkishCustomMainAndSubcommands() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("Commands.Main", "Evcil");
        config.set("Commands.Aliases", List.of("dostum"));
        config.set("Commands.Subcommands.ComeHere", List.of("getir", "yanıma"));
        config.set("Commands.Subcommands.Heal", List.of("canlandır"));
        config.set("Commands.Subcommands.Calm", List.of("durul"));

        List<String> warnings = new ArrayList<>();
        CommandSettings settings = CommandSettings.load(config, warnings::add);

        assertEquals("evcil", settings.main());
        assertEquals(List.of("dostum"), settings.aliases());
        assertEquals(CommandSettings.Action.COME_HERE, settings.action("GETİR"));
        assertEquals(CommandSettings.Action.COME_HERE, settings.action("yanıma"));
        assertEquals(CommandSettings.Action.HEAL, settings.action("CANLANDIR"));
        assertEquals(CommandSettings.Action.CALM, settings.action("DURUL"));
        assertNull(settings.action("buraya"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void repairsInvalidAndConflictingLabelsToReachableDefaults() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("Commands.Main", "boş luk");
        config.set("Commands.Subcommands.Help", List.of("aynı"));
        config.set("Commands.Subcommands.Dogs", List.of("aynı", "!"));
        List<String> warnings = new ArrayList<>();

        CommandSettings settings = CommandSettings.load(config, warnings::add);

        assertEquals("köpek", settings.main());
        assertEquals(CommandSettings.Action.HELP, settings.action("aynı"));
        assertEquals(CommandSettings.Action.DOGS, settings.action("liste"));
        assertFalse(warnings.isEmpty());

        settings.write(config);
        assertEquals(List.of("liste", "köpekler"), config.getStringList("Commands.Subcommands.Dogs"));
    }
}
