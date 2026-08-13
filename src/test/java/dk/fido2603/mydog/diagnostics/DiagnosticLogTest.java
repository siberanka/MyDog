package dk.fido2603.mydog.diagnostics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticLogTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-13T13:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path temporaryDirectory;

    @Test
    void flushesUtf8ContextAndStackTraceOnClose() throws Exception {
        Path file = temporaryDirectory.resolve("error.log");
        List<String> fallback = new ArrayList<>();
        LinkedHashMap<String, Object> context = new LinkedHashMap<>();
        context.put("köpek", "Ölüve");
        context.put("satır", "güvenli\nenjeksiyon");

        try (DiagnosticLog log = new DiagnosticLog(file, 16_384L, 3, fallback::add, CLOCK)) {
            log.write(DiagnosticLog.Severity.ERROR, "NAMETAG_TEST", "İsim görünmüyor", context,
                    new IllegalStateException("örnek hata"));
        }

        String saved = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(saved.contains("[2026-08-13T13:00:00Z] [ERROR] [NAMETAG_TEST]"), saved);
        assertTrue(saved.contains("köpek = Ölüve"), saved);
        assertTrue(saved.contains("satır = güvenli enjeksiyon"), saved);
        assertTrue(saved.contains("IllegalStateException: örnek hata"), saved);
        assertTrue(fallback.isEmpty(), fallback.toString());
    }

    @Test
    void rotatesWithinConfiguredRetentionLimit() throws Exception {
        Path file = temporaryDirectory.resolve("error.log");
        try (DiagnosticLog log = new DiagnosticLog(file, 1_024L, 2, ignored -> { }, CLOCK)) {
            for (int index = 0; index < 30; index++) {
                log.write(DiagnosticLog.Severity.WARN, "ROTATION_TEST", "x".repeat(180),
                        java.util.Map.of("index", index), null);
            }
        }

        assertTrue(Files.exists(file));
        assertTrue(Files.exists(temporaryDirectory.resolve("error.log.1")));
        assertTrue(Files.exists(temporaryDirectory.resolve("error.log.2")));
        assertFalse(Files.exists(temporaryDirectory.resolve("error.log.3")));
        assertTrue(Files.size(file) <= 1_024L);
        try (var files = Files.list(temporaryDirectory)) {
            assertEquals(3, files.count());
        }
    }
}
