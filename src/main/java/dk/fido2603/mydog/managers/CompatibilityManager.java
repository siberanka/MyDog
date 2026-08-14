package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.utils.MessageUtils;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Wolf;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Keeps MyDog ownership isolated from external mob systems and applies vanilla wolf names. */
public final class CompatibilityManager {
    private static final Set<String> EXTERNAL_NAMESPACES = Set.of("mythicmobs", "mcpets");
    private static final Set<String> EXTERNAL_METADATA = Set.of(
            "AlmPet", "MythicMob", "MythicMobType", "NPC", "CitizensNPC");
    private static final Set<String> EXTERNAL_SCOREBOARD_TAGS = Set.of(
            "mcpets", "mythicmob", "citizens_npc");
    private static final long WARNING_INTERVAL_MILLIS = 60_000L;

    private final MyDog plugin;
    private final NamespacedKey managedKey;
    private final NamespacedKey legacyNameDisplayKey;
    private boolean legacyDisplayCleanupComplete;
    private boolean started;

    public CompatibilityManager(MyDog plugin) {
        this.plugin = plugin;
        this.managedKey = new NamespacedKey(plugin, "managed-dog");
        this.legacyNameDisplayKey = new NamespacedKey(plugin, "name-display");
    }

    public void start() {
        started = true;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            removeLegacyNameDisplaysOnce();
            initializeLoadedNames();
        });
    }

    public void refreshLoadedNames() {
        if (!started) return;
        removeLegacyNameDisplaysOnce();
        initializeLoadedNames();
    }

    public boolean canRegister(Wolf wolf) {
        if (wolf == null || !wolf.isValid()) return false;
        if (isManaged(wolf) || MyDog.getDogManager().isDog(wolf.getUniqueId())) return true;
        if (hasExternalMarker(wolf)) return false;
        if (isMythicMob(wolf.getUniqueId())) return false;
        return wildStackAmount(wolf) <= 1;
    }

    public void markManaged(Wolf wolf) {
        wolf.getPersistentDataContainer().set(managedKey, PersistentDataType.BYTE, (byte) 1);
    }

    public boolean isManaged(Wolf wolf) {
        return wolf.getPersistentDataContainer().has(managedKey, PersistentDataType.BYTE);
    }

    public boolean applyNameDisplay(Wolf wolf, Component name, NameDisplaySettings.Mode mode) {
        if (wolf == null || name == null || mode == null) {
            plugin.getDiagnostics().warning("NAMETAG_INPUT_INVALID",
                    "Kurt adı uygulanamadı; kurt, ad veya gösterim modu boş.",
                    Map.of("wolf", String.valueOf(wolf), "name", String.valueOf(name),
                            "mode", String.valueOf(mode)));
            return false;
        }
        try {
            markManaged(wolf);
            wolf.customName(name);
            wolf.setCustomNameVisible(mode == NameDisplaySettings.Mode.KALICI);
            return true;
        } catch (RuntimeException | LinkageError exception) {
            plugin.getDiagnostics().errorRateLimited("vanilla-name-" + wolf.getUniqueId(),
                    WARNING_INTERVAL_MILLIS, "NAMETAG_APPLY_FAILED",
                    "Kurdun Vanilla isim etiketi uygulanamadı.",
                    Map.of("wolfUuid", wolf.getUniqueId(), "world", wolf.getWorld().getKey(),
                            "expectedName", MessageUtils.plain(name), "mode", mode.name()), exception);
            return false;
        }
    }

    public void cleanup(Wolf wolf) {
        if (wolf == null) return;
        removeLegacyPassengerDisplays(wolf);
        wolf.getPersistentDataContainer().remove(managedKey);
        wolf.setCustomNameVisible(true);
    }

    public void shutdown() {
        started = false;
        // Vanilla adları kurt entity'sine aittir; kapatılırken temizlenecek takip durumu yoktur.
    }

    private void initializeLoadedNames() {
        int loadedDogs = 0;
        int failedDogs = 0;
        for (var world : plugin.getServer().getWorlds()) {
            for (Wolf wolf : world.getEntitiesByClass(Wolf.class)) {
                if (!MyDog.getDogManager().isDog(wolf.getUniqueId())) continue;
                loadedDogs++;
                Dog dog = MyDog.getDogManager().getDog(wolf.getUniqueId());
                if (dog == null || !dog.setDogCustomName()) {
                    failedDogs++;
                    plugin.getDiagnostics().warningRateLimited("nametag-scan-failed-" + wolf.getUniqueId(),
                            WARNING_INTERVAL_MILLIS, "NAMETAG_STARTUP_APPLY_FAILED",
                            "Yüklü bir MyDog kurdunun Vanilla adı başlangıçta uygulanamadı.",
                            Map.of("wolfUuid", wolf.getUniqueId(), "world", world.getKey()));
                }
            }
        }
        plugin.getDiagnostics().infoRateLimited("nametag-loaded-scan", 10 * 60_000L,
                "NAMETAG_STARTUP_SCAN", "Yüklü MyDog kurtlarının Vanilla adları yenilendi.",
                Map.of("loadedDogs", loadedDogs, "failedDogs", failedDogs,
                        "mode", plugin.nameDisplayMode.name()));
    }

    /** Removes server entities created by MyDog 1.0.1-1.3.0 without starting a tracking task. */
    private void removeLegacyNameDisplaysOnce() {
        if (legacyDisplayCleanupComplete) return;
        legacyDisplayCleanupComplete = true;
        int removed = 0;
        for (var world : plugin.getServer().getWorlds()) {
            for (TextDisplay display : List.copyOf(world.getEntitiesByClass(TextDisplay.class))) {
                if (!display.getPersistentDataContainer().has(legacyNameDisplayKey, PersistentDataType.STRING)) {
                    continue;
                }
                display.remove();
                removed++;
            }
        }
        if (removed > 0) {
            plugin.getDiagnostics().info("LEGACY_NAMETAG_DISPLAYS_REMOVED",
                    "Eski MyDog hologram varlıkları kaldırıldı.", Map.of("removed", removed));
        }
    }

    private void removeLegacyPassengerDisplays(Wolf wolf) {
        for (Entity passenger : List.copyOf(wolf.getPassengers())) {
            if (passenger instanceof TextDisplay display
                    && display.getPersistentDataContainer().has(legacyNameDisplayKey, PersistentDataType.STRING)) {
                display.remove();
            }
        }
    }

    private boolean hasExternalMarker(Wolf wolf) {
        for (String metadata : EXTERNAL_METADATA) {
            if (wolf.hasMetadata(metadata)) return true;
        }
        for (NamespacedKey key : wolf.getPersistentDataContainer().getKeys()) {
            if (EXTERNAL_NAMESPACES.contains(key.getNamespace().toLowerCase(Locale.ROOT))) return true;
        }
        for (String tag : wolf.getScoreboardTags()) {
            if (EXTERNAL_SCOREBOARD_TAGS.contains(tag.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private boolean isMythicMob(UUID entityId) {
        Plugin mythic = enabledPlugin("MythicMobs");
        if (mythic == null) return false;
        try {
            Class<?> api = Class.forName("io.lumine.mythic.bukkit.MythicBukkit", true,
                    mythic.getClass().getClassLoader());
            Object instance = api.getMethod("inst").invoke(null);
            Object manager = instance.getClass().getMethod("getMobManager").invoke(instance);
            try {
                return (boolean) manager.getClass().getMethod("isActiveMob", UUID.class).invoke(manager, entityId);
            } catch (NoSuchMethodException ignored) {
                Object result = manager.getClass().getMethod("getActiveMob", UUID.class).invoke(manager, entityId);
                return result instanceof java.util.Optional<?> optional && optional.isPresent();
            }
        } catch (ReflectiveOperationException | LinkageError exception) {
            integrationFailure("MythicMobs", mythic, exception);
            return false;
        }
    }

    private int wildStackAmount(Wolf wolf) {
        Plugin stacker = enabledPlugin("WildStacker");
        if (stacker == null) return 1;
        try {
            Class<?> api = Class.forName("com.bgsoftware.wildstacker.api.WildStackerAPI", true,
                    stacker.getClass().getClassLoader());
            Method amount = api.getMethod("getEntityAmount", org.bukkit.entity.LivingEntity.class);
            return Math.max(1, ((Number) amount.invoke(null, wolf)).intValue());
        } catch (ReflectiveOperationException | LinkageError exception) {
            integrationFailure("WildStacker", stacker, exception);
            return 1;
        }
    }

    private Plugin enabledPlugin(String name) {
        Plugin found = plugin.getServer().getPluginManager().getPlugin(name);
        return found != null && found.isEnabled() ? found : null;
    }

    private void integrationFailure(String integration, Plugin dependency, Throwable exception) {
        plugin.getDiagnostics().errorRateLimited("integration-" + integration,
                WARNING_INTERVAL_MILLIS, "INTEGRATION_API_FAILURE",
                integration + " API denetimi kullanılamadı; sürüm/API uyumsuzluğu olabilir.",
                Map.of("integration", integration,
                        "version", dependency.getPluginMeta().getVersion(),
                        "exceptionType", exception.getClass().getName(),
                        "exceptionMessage", String.valueOf(exception.getMessage())), exception);
    }
}
