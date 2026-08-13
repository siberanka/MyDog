package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LanguageFileSynchronizerTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-13T12:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path temporaryDirectory;

    @Test
    void repairsOnceAfterBackingUpAndPreservesValidCustomMessages() throws Exception {
        Path file = temporaryDirectory.resolve("lang.yml");
        Files.writeString(file, """
                schema-version: 0
                general:
                  prefix: '&d[Özel] '
                  unknown-command: 42
                  gereksiz: anlamsız
                overview:
                  title: '&eYer tutucusu bozuk başlık'
                pet:
                  level-up: '&5[{chatPrefix}] Özel {dogName} {level}'
                gereksiz-bölüm: {}
                """, StandardCharsets.UTF_8);

        LanguageFileSynchronizer.Result first = LanguageFileSynchronizer.synchronize(
                file, defaults(), Map.of("general.unknown-command", "&cTaşınan /{command} {help}"), CLOCK);

        assertNotNull(first.backup());
        assertTrue(Files.readString(first.backup()).contains("gereksiz"));
        assertEquals("&d[Özel] ", first.configuration().getString("general.prefix"));
        assertEquals("&cTaşınan /{command} {help}", first.configuration().getString("general.unknown-command"));
        assertEquals("&e---------------- MyDog {version} ----------------",
                first.configuration().getString("overview.title"));
        assertEquals("&5{prefix} Özel {dogName} {level}",
                first.configuration().getString("pet.level-up"));
        assertFalse(first.configuration().contains("general.gereksiz"));
        assertFalse(first.configuration().contains("gereksiz-bölüm"));
        assertEquals(LanguageFileSynchronizer.SCHEMA_VERSION,
                first.configuration().getInt("schema-version"));

        LanguageFileSynchronizer.Result second = LanguageFileSynchronizer.synchronize(
                file, defaults(), Map.of(), CLOCK);
        assertNull(second.backup(), "Doğrulanmış dosya her açılışta yeniden yazılmamalı");
        assertTrue(second.repairs().isEmpty(), "Varsayılan dosya doğrulama döngüsü üretmemeli");
    }

    @Test
    void malformedYamlIsBackedUpBeforeDefaultsReplaceIt() throws Exception {
        Path file = temporaryDirectory.resolve("lang.yml");
        Files.writeString(file, "general: [bozuk", StandardCharsets.UTF_8);

        LanguageFileSynchronizer.Result result = LanguageFileSynchronizer.synchronize(
                file, defaults(), Map.of(), CLOCK);

        assertNotNull(result.backup());
        assertEquals("general: [bozuk", Files.readString(result.backup()));
        assertEquals("&b[MyDog] &r", result.configuration().getString("general.prefix"));
    }

    @Test
    void invalidBundledDefaultsFailBeforeUserFileIsTouched() throws Exception {
        Path file = temporaryDirectory.resolve("lang.yml");
        Files.writeString(file, "korunacak: true", StandardCharsets.UTF_8);
        YamlConfiguration invalidDefaults = new YamlConfiguration();
        invalidDefaults.set("schema-version", LanguageFileSynchronizer.SCHEMA_VERSION);
        invalidDefaults.set("general.prefix", " ");

        assertThrows(IllegalStateException.class, () -> LanguageFileSynchronizer.synchronize(
                file, invalidDefaults, Map.of(), CLOCK));
        assertEquals("korunacak: true", Files.readString(file));
    }

    @Test
    void newLanguageFileKeepsBundledEditingInstructions() throws Exception {
        Path file = temporaryDirectory.resolve("lang.yml");

        LanguageFileSynchronizer.synchronize(file, defaults(), Map.of(), CLOCK);

        String saved = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(saved.contains("# MyDog Türkçe mesaj dosyası"), saved);
    }

    private YamlConfiguration defaults() throws Exception {
        YamlConfiguration configuration = new YamlConfiguration();
        configuration.options().parseComments(true);
        try (var stream = getClass().getClassLoader().getResourceAsStream("lang.yml")) {
            assertNotNull(stream);
            configuration.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return configuration;
    }
}
