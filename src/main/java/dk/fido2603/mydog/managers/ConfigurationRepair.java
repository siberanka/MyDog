package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import org.bukkit.configuration.file.FileConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Creates one recoverable config.yml backup before atomically persisting validated settings. */
public final class ConfigurationRepair {
    private ConfigurationRepair() {
    }

    public static Path backupAndSave(MyDog plugin, FileConfiguration config) throws IOException {
        Path path = plugin.getDataFolder().toPath().resolve("config.yml");
        Path backup = Files.exists(path) ? LanguageFileSynchronizer.backup(path, java.time.Clock.systemUTC()) : null;
        LanguageFileSynchronizer.atomicSave(path, config);
        return backup;
    }
}
