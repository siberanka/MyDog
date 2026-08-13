package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.utils.MessageUtils;
import dk.fido2603.mydog.utils.TimeUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

public final class LanguageManager {
    private static final String LEGACY_CHAT_PREFIX = "Settings.ChatPrefix";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9]*)}");
    private static final Map<String, String> LEGACY_PATHS = Map.of(
            "pet.level-up", "PlayerInteraction.LevelUpString",
            "pet.teleport-no-safe-location", "PlayerInteraction.CannotTeleportTameableString",
            "pet.new", "PlayerInteraction.NewDogString",
            "pet.dead", "PlayerInteraction.DeadDogString",
            "pet.dead-level", "PlayerInteraction.DeadDogLevelString",
            "pet.come-here", "PlayerInteraction.CommandComehereString"
    );

    private final MyDog plugin;
    private volatile YamlConfiguration messages = new YamlConfiguration();

    public LanguageManager(MyDog plugin) {
        this.plugin = plugin;
    }

    public void reloadAndMigrate(FileConfiguration mainConfig) {
        try {
            YamlConfiguration defaults = loadBundledDefaults();
            Map<String, String> migrations = legacyValues(mainConfig);
            boolean legacyPathsPresent = legacyPathsPresent(mainConfig);
            Path langPath = plugin.getDataFolder().toPath().resolve("lang.yml");
            LanguageFileSynchronizer.Result result = LanguageFileSynchronizer.synchronize(langPath, defaults, migrations);
            this.messages = result.configuration();
            if (result.backup() != null) {
                plugin.getLogger().warning("lang.yml düzeltildi; yedek: " + result.backup().getFileName());
            }
            if (legacyPathsPresent) migrateMainConfig(mainConfig);
        } catch (IOException | InvalidConfigurationException exception) {
            throw new IllegalStateException("lang.yml güvenli biçimde yüklenemedi", exception);
        }
    }

    public Component message(String key, Object... replacements) {
        String template = messages.getString(key);
        if (template == null) {
            plugin.getLogger().severe("Doğrulanmış lang.yml içinde mesaj anahtarı bulunamadı: " + key);
            plugin.getDiagnostics().errorRateLimited("lang-key-" + key, 60_000L,
                    "LANG_RUNTIME_KEY_MISSING",
                    "Doğrulamadan geçmiş lang.yml içinde çalışma anında mesaj anahtarı bulunamadı.",
                    Map.of("key", key), null);
            return Component.empty();
        }
        if (replacements.length % 2 != 0) throw new IllegalArgumentException("Yer tutucular anahtar/değer çifti olmalı");
        Map<String, Component> values = new LinkedHashMap<>();
        if (plugin.getCommandManager() != null) values.putAll(plugin.getCommandManager().languagePlaceholders());
        if (!"general.prefix".equals(key)) {
            values.put("prefix", render(messages.getString("general.prefix", "&b[MyDog] &r"), values));
        }
        for (int index = 0; index < replacements.length; index += 2) {
            String name = String.valueOf(replacements[index]);
            Object value = replacements[index + 1];
            values.put(name, value instanceof Component component ? component : Component.text(String.valueOf(value)));
        }
        return render(template, values);
    }

    public void send(CommandSender sender, String key, Object... replacements) {
        sender.sendMessage(message(key, replacements));
    }

    public Component duration(long millis) {
        TimeUtils.DurationParts parts = TimeUtils.splitMillis(millis);
        if (parts.days() > 0 && parts.hours() > 0 && parts.minutes() > 0) {
            return message("duration.days-hours-minutes", "days", parts.days(), "hours", parts.hours(),
                    "minutes", parts.minutes());
        }
        if (parts.days() > 0 && parts.hours() > 0) {
            return message("duration.days-hours", "days", parts.days(), "hours", parts.hours());
        }
        if (parts.days() > 0) return message("duration.days", "days", parts.days());
        if (parts.hours() > 0 && parts.minutes() > 0) {
            return message("duration.hours-minutes", "hours", parts.hours(), "minutes", parts.minutes());
        }
        if (parts.hours() > 0) return message("duration.hours", "hours", parts.hours());
        return message("duration.minutes", "minutes", parts.minutes());
    }

    static Component render(String template, Map<String, Component> replacements) {
        TextReplacementConfig placeholders = TextReplacementConfig.builder()
                .match(PLACEHOLDER)
                .replacement((match, ignored) -> replacements.getOrDefault(
                        match.group(1), Component.text(match.group())))
                .build();
        return MessageUtils.legacy(template).replaceText(placeholders);
    }

    private YamlConfiguration loadBundledDefaults() throws IOException, InvalidConfigurationException {
        InputStream resource = plugin.getResource("lang.yml");
        if (resource == null) throw new IOException("JAR içinde lang.yml bulunamadı");
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.options().parseComments(true);
        try (InputStreamReader reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
            defaults.load(reader);
        }
        return defaults;
    }

    static Map<String, String> legacyValues(FileConfiguration mainConfig) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, String> migration : LEGACY_PATHS.entrySet()) {
            if (!mainConfig.isSet(migration.getValue())) continue;
            Object value = mainConfig.get(migration.getValue());
            if (value instanceof String message && !message.isBlank()) {
                values.put(migration.getKey(), message
                        .replace("{dogNameColor}{dogName}", "{dogName}")
                        .replace("{deadDogLevelString}", "{deadDogLevel}"));
            }
        }
        Object legacyPrefix = mainConfig.get(LEGACY_CHAT_PREFIX);
        if (legacyPrefix instanceof String prefix && !prefix.isBlank()) {
            values.put("general.prefix", "&b[" + prefix + "] &r");
        }
        return values;
    }

    static boolean legacyPathsPresent(FileConfiguration mainConfig) {
        return mainConfig.isSet(LEGACY_CHAT_PREFIX) || LEGACY_PATHS.values().stream().anyMatch(mainConfig::isSet);
    }

    static void removeLegacyPaths(FileConfiguration mainConfig) {
        for (String path : LEGACY_PATHS.values()) mainConfig.set(path, null);
        mainConfig.set(LEGACY_CHAT_PREFIX, null);
    }

    private void migrateMainConfig(FileConfiguration mainConfig) throws IOException {
        Path configPath = plugin.getDataFolder().toPath().resolve("config.yml");
        if (Files.exists(configPath)) {
            Path backup = LanguageFileSynchronizer.backup(configPath, java.time.Clock.systemUTC());
            plugin.getLogger().warning("Eski mesajlar lang.yml dosyasına taşındı; config.yml yedeği: "
                    + backup.getFileName());
        }
        removeLegacyPaths(mainConfig);
        LanguageFileSynchronizer.atomicSave(configPath, mainConfig);
    }
}
