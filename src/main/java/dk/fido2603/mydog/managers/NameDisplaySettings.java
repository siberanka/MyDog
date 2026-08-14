package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class NameDisplaySettings {
    public static final String PATH = "DogSettings.NameDisplayMode";
    static final String LEGACY_HOVER_PATH = "DogSettings.OnlyShowNametagOnHover";
    static final String LEGACY_HEIGHT_PATH = "DogSettings.NameDisplayHeight";
    public static final Mode DEFAULT_MODE = Mode.KALICI;

    private NameDisplaySettings() {
    }

    public static Result load(FileConfiguration config) {
        Objects.requireNonNull(config, "config");
        Object raw = config.get(PATH);
        boolean obsoleteEntries = config.isSet(LEGACY_HOVER_PATH) || config.isSet(LEGACY_HEIGHT_PATH);
        if (raw == null) {
            Mode migrated = config.isBoolean(LEGACY_HOVER_PATH) && config.getBoolean(LEGACY_HOVER_PATH)
                    ? Mode.HOVER : DEFAULT_MODE;
            return new Result(migrated, obsoleteEntries, null);
        }
        if (!(raw instanceof String supplied) || supplied.isBlank()) {
            return new Result(DEFAULT_MODE, true, String.valueOf(raw));
        }
        String normalized = supplied.trim().toUpperCase(Locale.ROOT);
        if (normalized.equals("AUTO") || normalized.equals("PACKET_EVENTS")
                || normalized.equals("DISPLAY_ENTITY")) {
            Mode migrated = config.isBoolean(LEGACY_HOVER_PATH) && config.getBoolean(LEGACY_HOVER_PATH)
                    ? Mode.HOVER : DEFAULT_MODE;
            return new Result(migrated, true, supplied);
        }
        try {
            Mode mode = Mode.valueOf(normalized);
            return new Result(mode, obsoleteEntries || !mode.name().equals(supplied), supplied);
        } catch (IllegalArgumentException ignored) {
            return new Result(DEFAULT_MODE, true, supplied);
        }
    }

    public static void write(FileConfiguration config, Mode mode) {
        config.set(PATH, mode.name());
        config.setComments(PATH, List.of(
                "KALICI: Kurdun kendi Vanilla isim etiketi her zaman görünür.",
                "HOVER: Kurdun kendi Vanilla isim etiketi yalnızca nişangâh üzerindeyken görünür.",
                "MyDog ayrı hologram, display entity veya takip görevi oluşturmaz."
        ));
        config.set(LEGACY_HOVER_PATH, null);
        config.set(LEGACY_HEIGHT_PATH, null);
    }

    public enum Mode {
        KALICI,
        HOVER
    }

    public record Result(Mode mode, boolean repaired, String suppliedValue) {
    }
}
