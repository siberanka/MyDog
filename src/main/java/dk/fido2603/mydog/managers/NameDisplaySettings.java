package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class NameDisplaySettings {
    public static final String PATH = "DogSettings.NameDisplayMode";
    public static final Mode DEFAULT_MODE = Mode.AUTO;

    private NameDisplaySettings() {
    }

    public static Result load(FileConfiguration config) {
        Objects.requireNonNull(config, "config");
        Object raw = config.get(PATH);
        if (raw == null) return new Result(DEFAULT_MODE, false, null);
        if (!(raw instanceof String supplied) || supplied.isBlank()) {
            return new Result(DEFAULT_MODE, true, String.valueOf(raw));
        }
        try {
            Mode mode = Mode.valueOf(supplied.trim().toUpperCase(Locale.ROOT));
            return new Result(mode, !mode.name().equals(supplied), supplied);
        } catch (IllegalArgumentException ignored) {
            return new Result(DEFAULT_MODE, true, supplied);
        }
    }

    public static void write(FileConfiguration config, Mode mode) {
        config.set(PATH, mode.name());
        config.setComments(PATH, List.of(
                "AUTO: PacketEvents yüklüyse paket tabanlı sahte isim etiketi, değilse TextDisplay kullanır.",
                "PACKET_EVENTS: PacketEvents'i tercih eder; API kullanılamazsa güvenli biçimde TextDisplay'e düşer.",
                "DISPLAY_ENTITY: Her zaman sunucu taraflı TextDisplay kullanır."
        ));
    }

    public enum Mode {
        AUTO,
        PACKET_EVENTS,
        DISPLAY_ENTITY
    }

    public record Result(Mode mode, boolean repaired, String suppliedValue) {
    }
}
