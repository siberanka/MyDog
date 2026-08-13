package dk.fido2603.mydog.managers;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Validates level-up sounds without making optional feedback fatal to gameplay events. */
public final class SoundSettings {
    public static final String PATH = "PlayerInteraction.LevelUpSound";
    public static final String DEFAULT_SOUND = "minecraft:entity.wolf.ambient";
    private static final String REMOVED_HOWL = "ENTITY_WOLF_HOWL";
    private static final Pattern KEY = Pattern.compile("[a-z0-9._-]+:[a-z0-9/._-]+");

    private SoundSettings() {
    }

    public static Result load(FileConfiguration config) {
        Map<String, String> vanillaSounds = new HashMap<>();
        for (Sound sound : Registry.SOUNDS) {
            NamespacedKey key = Registry.SOUNDS.getKey(sound);
            if (key == null) continue;
            String canonical = key.toString();
            vanillaSounds.put(canonical, canonical);
            if (NamespacedKey.MINECRAFT.equals(key.getNamespace())) {
                vanillaSounds.put(toLegacyName(key.getKey()), canonical);
            }
        }
        return load(config, vanillaSounds);
    }

    static Result load(FileConfiguration config, Set<String> vanillaSounds) {
        Map<String, String> indexed = new HashMap<>();
        for (String sound : vanillaSounds) {
            if (sound == null) continue;
            String canonical = sound.toLowerCase(Locale.ROOT);
            indexed.put(canonical, canonical);
            int separator = canonical.indexOf(':');
            if (separator >= 0 && canonical.substring(0, separator).equals(NamespacedKey.MINECRAFT)) {
                indexed.put(toLegacyName(canonical.substring(separator + 1)), canonical);
            }
        }
        return load(config, indexed);
    }

    private static Result load(FileConfiguration config, Map<String, String> vanillaSounds) {
        Objects.requireNonNull(config, "config");
        Object raw = config.get(PATH);
        if (!(raw instanceof String supplied) || supplied.isBlank()) {
            return new Result(DEFAULT_SOUND, true, String.valueOf(raw));
        }

        String trimmed = supplied.trim();
        if (REMOVED_HOWL.equalsIgnoreCase(trimmed)) {
            return new Result(DEFAULT_SOUND, true, trimmed);
        }

        String normalized = trimmed.toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) {
            String resolved = normalized.contains(".") || normalized.contains("/")
                    ? vanillaSounds.get(NamespacedKey.MINECRAFT + ":" + normalized)
                    : vanillaSounds.get(normalized.toUpperCase(Locale.ROOT));
            return resolved == null
                    ? new Result(DEFAULT_SOUND, true, trimmed)
                    : new Result(resolved, !resolved.equals(trimmed), trimmed);
        }
        if (!KEY.matcher(normalized).matches()) return new Result(DEFAULT_SOUND, true, trimmed);

        if (normalized.startsWith(NamespacedKey.MINECRAFT + ":")) {
            // Keep the built-in fallback stable even on a broken fork registry; avoids repair loops.
            if (DEFAULT_SOUND.equals(normalized)) return new Result(DEFAULT_SOUND, false, trimmed);
            String resolved = vanillaSounds.get(normalized);
            return resolved == null
                    ? new Result(DEFAULT_SOUND, true, trimmed)
                    : new Result(resolved, !resolved.equals(trimmed), trimmed);
        }

        // A non-Minecraft namespace may be supplied by a resource pack; Bukkit plays it by string.
        return new Result(normalized, !normalized.equals(trimmed), trimmed);
    }

    public static void write(FileConfiguration config, String soundKey) {
        config.set(PATH, soundKey);
        config.setComments(PATH, List.of(
                "Vanilla örneği: minecraft:entity.wolf.ambient",
                "Resource-pack sesleri namespace:path biçiminde kullanılabilir."
        ));
    }

    private static String toLegacyName(String path) {
        return path.replace('.', '_').replace('/', '_').toUpperCase(Locale.ROOT);
    }

    public record Result(String soundKey, boolean repaired, String suppliedValue) {
    }
}
