package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TeamProtectionSettingsTest {
    @Test
    void missingSettingsAreAddedWithSafeDefaults() {
        YamlConfiguration config = new YamlConfiguration();

        TeamProtectionSettings.Result result = TeamProtectionSettings.load(config);

        assertEquals(TeamProtectionSettings.DEFAULTS, result.settings());
        assertTrue(result.repaired());
        result.settings().write(config);
        assertTrue(config.getBoolean("Compatibility.TeamProtection.Enabled"));
        assertTrue(config.getBoolean("Compatibility.TeamProtection.BetterTeams"));
        assertTrue(config.getBoolean("Compatibility.TeamProtection.SimpleClans"));
        assertTrue(config.getBoolean("Compatibility.TeamProtection.Towny"));
        assertTrue(config.getBoolean("Compatibility.TeamProtection.ScoreboardFallback"));
    }

    @Test
    void invalidTypesFailClosedToEnabledDefaults() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("Compatibility.TeamProtection.Enabled", "evet");
        config.set("Compatibility.TeamProtection.BetterTeams", false);
        config.set("Compatibility.TeamProtection.SimpleClans", 1);
        config.set("Compatibility.TeamProtection.Towny", true);
        config.set("Compatibility.TeamProtection.ScoreboardFallback", false);

        TeamProtectionSettings.Result result = TeamProtectionSettings.load(config);

        assertTrue(result.repaired());
        assertTrue(result.settings().enabled());
        assertFalse(result.settings().betterTeams());
        assertTrue(result.settings().simpleClans());
        assertTrue(result.settings().towny());
        assertFalse(result.settings().scoreboard());
    }

    @Test
    void validSettingsRemainStable() {
        YamlConfiguration config = new YamlConfiguration();
        TeamProtectionSettings configured = new TeamProtectionSettings(false, false, true, false, true);
        configured.write(config);

        TeamProtectionSettings.Result result = TeamProtectionSettings.load(config);

        assertEquals(configured, result.settings());
        assertFalse(result.repaired());
    }
}
