package dk.fido2603.mydog.resources;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PluginDescriptorTest {
    @Test
    void descriptorPublishesOnlyTurkishBaseCommand() throws IOException {
        try (var stream = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(stream);
            String descriptor = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
            assertTrue(descriptor.contains("  köpek:\n"));
            assertFalse(descriptor.contains("  kopek:\n"));
            assertFalse(descriptor.contains("  mydog:\n"));
            assertTrue(descriptor.contains("  mydog.heal:\n"));
            assertTrue(descriptor.contains("  mydog.limit.bypass:\n"));
            assertFalse(descriptor.contains("aliases:"));

            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new StringReader(descriptor));
            assertEquals(List.of("HeroGamers", "siberanka"), yaml.getStringList("authors"));
            assertTrue(yaml.getStringList("softdepend").containsAll(
                    List.of("MythicMobs", "MCPets", "ModelEngine", "BetterModel", "WildStacker", "packetevents",
                            "BetterTeams", "SimpleClans", "Towny")));
            assertTrue(yaml.isConfigurationSection("commands.köpek"));
            assertEquals(List.of("köpek"), yaml.getConfigurationSection("commands").getKeys(false).stream().toList());
            assertFalse(yaml.contains("permissions.mydog.revive"));
            assertTrue(yaml.getBoolean("permissions.mydog.all.children.mydog.update"));
            assertTrue(yaml.getBoolean("permissions.mydog.all.children.mydog.calm"));
            assertTrue(yaml.getBoolean("permissions.mydog.calm.default"));
            assertEquals("op", yaml.getString("permissions.mydog.limit.bypass.default"));
        }
    }
}
