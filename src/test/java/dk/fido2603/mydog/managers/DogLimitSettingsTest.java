package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DogLimitSettingsTest {
    @Test
    void defaultsToUnlimitedAndBypassAlwaysWins() {
        DogLimitSettings settings = DogLimitSettings.load(new YamlConfiguration()).settings();

        assertEquals(-1, settings.limitFor(node -> false));
        assertEquals(-1, settings.limitFor(DogLimitSettings.BYPASS_PERMISSION::equals));
    }

    @Test
    void highestMatchingGroupLimitWinsOverDefault() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(DogLimitSettings.DEFAULT_PATH, 3);
        config.set(DogLimitSettings.GROUPS_PATH + ".vip", 10);
        config.set(DogLimitSettings.GROUPS_PATH + ".mvip", 25);
        DogLimitSettings settings = DogLimitSettings.load(config).settings();
        Set<String> nodes = Set.of("mydog.limit.vip", "mydog.limit.mvip");

        assertEquals(25, settings.limitFor(nodes::contains));
        assertEquals(3, settings.limitFor(node -> false));
    }

    @Test
    void invalidGroupsAreDroppedAndFiniteUnlimitedGroupIsSupported() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(DogLimitSettings.DEFAULT_PATH, -1);
        config.set(DogLimitSettings.GROUPS_PATH + ".sinirsiz", -1);
        config.set(DogLimitSettings.GROUPS_PATH + ".BOZUK!", 4);
        config.set(DogLimitSettings.GROUPS_PATH + ".fazla", 10_001);

        DogLimitSettings.Result result = DogLimitSettings.load(config);

        assertTrue(result.repaired());
        assertEquals(-1, result.settings().limitFor("mydog.limit.sinirsiz"::equals));
    }

    @Test
    void programmaticGroupMapIsValidatedLikeAParsedYamlSection() {
        YamlConfiguration config = new YamlConfiguration();
        config.set(DogLimitSettings.DEFAULT_PATH, 2);
        config.set(DogLimitSettings.GROUPS_PATH, Map.of("vip", 8));

        DogLimitSettings.Result result = DogLimitSettings.load(config);

        assertFalse(result.repaired());
        assertEquals(8, result.settings().limitFor("mydog.limit.vip"::equals));
    }
}
