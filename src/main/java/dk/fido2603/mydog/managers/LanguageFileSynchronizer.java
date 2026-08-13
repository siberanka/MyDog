package dk.fido2603.mydog.managers;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.file.FileConfiguration;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class LanguageFileSynchronizer {
    static final int SCHEMA_VERSION = 2;
    private static final long MAX_FILE_BYTES = 1_048_576L;
    private static final int MAX_MESSAGE_LENGTH = 8_192;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9]*)}");
    private static final DateTimeFormatter BACKUP_TIME = DateTimeFormatter
            .ofPattern("uuuuMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private LanguageFileSynchronizer() {
    }

    static Result synchronize(Path target, YamlConfiguration defaults, Map<String, String> migrations) throws IOException {
        return synchronize(target, defaults, migrations, Clock.systemUTC());
    }

    static Result synchronize(Path target, YamlConfiguration defaults, Map<String, String> migrations, Clock clock)
            throws IOException {
        Set<String> canonicalKeys = validateDefaults(defaults);
        Path safeTarget = validateTarget(target);
        boolean existed = Files.exists(safeTarget, LinkOption.NOFOLLOW_LINKS);
        YamlConfiguration current = new YamlConfiguration();
        List<String> repairs = new ArrayList<>();
        Path backup = null;

        if (existed) {
            if (Files.size(safeTarget) > MAX_FILE_BYTES) {
                backup = backup(safeTarget, clock);
                copyDefaults(defaults, current, canonicalKeys);
                repairs.add("dosya boyut sınırını aştığı için varsayılanlara döndürüldü");
                atomicSave(safeTarget, current);
                return new Result(current, backup, List.copyOf(repairs));
            }
            try {
                current.options().parseComments(true);
                try (var reader = Files.newBufferedReader(safeTarget, StandardCharsets.UTF_8)) {
                    current.load(reader);
                }
            } catch (InvalidConfigurationException exception) {
                backup = backup(safeTarget, clock);
                copyDefaults(defaults, current, canonicalKeys);
                repairs.add("YAML biçimi bozuk olduğu için varsayılanlara döndürüldü");
                atomicSave(safeTarget, current);
                return new Result(current, backup, List.copyOf(repairs));
            }
        }
        Set<String> allowedKeys = new HashSet<>(canonicalKeys);
        allowedKeys.add("schema-version");
        for (String key : new LinkedHashSet<>(current.getKeys(true))) {
            Object value = current.get(key);
            if (!(value instanceof ConfigurationSection) && !allowedKeys.contains(key)) {
                current.set(key, null);
                repairs.add("tanınmayan girdi kaldırıldı: " + key);
            }
        }
        Set<String> allowedSections = new HashSet<>();
        for (String key : canonicalKeys) {
            int separator = key.indexOf('.');
            while (separator > 0) {
                allowedSections.add(key.substring(0, separator));
                separator = key.indexOf('.', separator + 1);
            }
        }
        List<String> sections = current.getKeys(true).stream()
                .filter(key -> current.get(key) instanceof ConfigurationSection)
                .sorted((left, right) -> Integer.compare(right.length(), left.length()))
                .toList();
        for (String section : sections) {
            if (!allowedSections.contains(section)) {
                current.set(section, null);
                repairs.add("tanınmayan bölüm kaldırıldı: " + section);
            }
        }

        if (!validSchemaVersion(current.get("schema-version"))) {
            current.set("schema-version", SCHEMA_VERSION);
            repairs.add("schema-version güncellendi");
        }

        for (String key : canonicalKeys) {
            Object existing = current.get(key);
            if (existing instanceof String message && message.contains("{chatPrefix}")) {
                existing = message.replace("[{chatPrefix}]", "{prefix}")
                        .replace("{chatPrefix}", "{prefix}");
                current.set(key, existing);
                repairs.add("eski prefix yer tutucusu güncellendi: " + key);
            }
            String defaultMessage = defaults.getString(key);
            if (validMessage(existing) && placeholders((String) existing).equals(placeholders(defaultMessage))) continue;
            String migrated = migrations.get(key);
            current.set(key, validMessage(migrated)
                    && placeholders(migrated).equals(placeholders(defaultMessage)) ? migrated : defaultMessage);
            repairs.add(existing == null ? "eksik girdi eklendi: " + key : "geçersiz girdi düzeltildi: " + key);
        }

        if (!repairs.isEmpty() || !existed) {
            if (existed && backup == null) backup = backup(safeTarget, clock);
            mergeDefaultComments(defaults, current, canonicalKeys);
            atomicSave(safeTarget, current);
        }
        return new Result(current, backup, List.copyOf(repairs));
    }

    static Path backup(Path source, Clock clock) throws IOException {
        Path safeSource = validateTarget(source);
        String suffix = ".bak-" + BACKUP_TIME.format(Instant.now(clock));
        Path candidate = safeSource.resolveSibling(safeSource.getFileName() + suffix);
        int collision = 1;
        while (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            candidate = safeSource.resolveSibling(safeSource.getFileName() + suffix + "-" + collision++);
        }
        Files.copy(safeSource, candidate, StandardCopyOption.COPY_ATTRIBUTES);
        return candidate;
    }

    static void atomicSave(Path target, FileConfiguration configuration) throws IOException {
        Path safeTarget = validateTarget(target);
        Path parent = safeTarget.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, safeTarget.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temporary, configuration.saveToString(), StandardCharsets.UTF_8,
                    StandardOpenOption.TRUNCATE_EXISTING);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            try {
                Files.move(temporary, safeTarget, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, safeTarget, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path validateTarget(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent == null) throw new IOException("Dil dosyasının üst dizini yok");
        Files.createDirectories(parent);
        if (Files.isSymbolicLink(normalized)) throw new IOException("Sembolik bağlantıya yapılandırma yazılamaz");
        return normalized;
    }

    private static Set<String> validateDefaults(YamlConfiguration defaults) {
        if (!validSchemaVersion(defaults.get("schema-version"))) {
            throw new IllegalStateException("Paketlenmiş lang.yml schema-version geçersiz");
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String key : defaults.getKeys(true)) {
            Object value = defaults.get(key);
            if (value instanceof ConfigurationSection || key.equals("schema-version")) continue;
            if (!validMessage(value)) throw new IllegalStateException("Paketlenmiş lang.yml girdisi geçersiz: " + key);
            keys.add(key);
        }
        if (keys.isEmpty()) throw new IllegalStateException("Paketlenmiş lang.yml mesaj içermiyor");
        return keys;
    }

    private static boolean validMessage(Object value) {
        return value instanceof String message && !message.isBlank() && message.length() <= MAX_MESSAGE_LENGTH
                && message.codePoints().noneMatch(codePoint -> Character.isISOControl(codePoint)
                && codePoint != '\n' && codePoint != '\r');
    }

    private static boolean validSchemaVersion(Object value) {
        return value instanceof Number number
                && number.intValue() == SCHEMA_VERSION
                && Double.compare(number.doubleValue(), SCHEMA_VERSION) == 0;
    }

    private static Set<String> placeholders(String message) {
        Set<String> names = new HashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(message);
        while (matcher.find()) names.add(matcher.group(1));
        return names;
    }

    private static void copyDefaults(YamlConfiguration source, YamlConfiguration target, Set<String> keys) {
        target.set("schema-version", SCHEMA_VERSION);
        for (String key : keys) target.set(key, source.getString(key));
        mergeDefaultComments(source, target, keys);
    }

    private static void mergeDefaultComments(YamlConfiguration source, YamlConfiguration target, Set<String> keys) {
        Set<String> paths = new LinkedHashSet<>(keys);
        paths.add("schema-version");
        for (String key : paths) {
            if (target.getComments(key).isEmpty() && !source.getComments(key).isEmpty()) {
                target.setComments(key, source.getComments(key));
            }
            if (target.getInlineComments(key).isEmpty() && !source.getInlineComments(key).isEmpty()) {
                target.setInlineComments(key, source.getInlineComments(key));
            }
        }
    }

    record Result(YamlConfiguration configuration, Path backup, List<String> repairs) {
    }
}
