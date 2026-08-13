package dk.fido2603.mydog.resources;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class LanguageResourceTest {
    private static final Pattern LANGUAGE_KEY = Pattern.compile(
            "\\\"((?:general|overview|help|command|pet|update|duration)\\.[^\\\"]+)\\\"");

    @Test
    void bundledLanguageContainsEveryKeyReferencedByProductionCode() throws Exception {
        YamlConfiguration language = loadLanguage();
        try (var sources = Files.walk(Path.of("src/main/java"))) {
            for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = LANGUAGE_KEY.matcher(Files.readString(source, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    assertTrue(language.isString(matcher.group(1)),
                            () -> source + " eksik lang.yml anahtarına başvuruyor: " + matcher.group(1));
                }
            }
        }
    }

    @Test
    void overviewHasOneEditableTitleAndNoAuthorMessage() throws Exception {
        YamlConfiguration language = loadLanguage();
        assertTrue(language.getString("overview.title", "").contains("{version}"));
        assertFalse(language.saveToString().contains("Yazarlar:"));
        ConfigurationSection overview = language.getConfigurationSection("overview");
        assertNotNull(overview);
        assertEquals(Set.of("title", "dog-count", "help-hint"), overview.getKeys(false));
    }

    private YamlConfiguration loadLanguage() throws Exception {
        YamlConfiguration language = new YamlConfiguration();
        try (var stream = getClass().getClassLoader().getResourceAsStream("lang.yml")) {
            assertNotNull(stream);
            language.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return language;
    }
}
