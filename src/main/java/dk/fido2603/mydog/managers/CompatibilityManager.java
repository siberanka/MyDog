package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.utils.MessageUtils;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Wolf;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class CompatibilityManager {
    private static final Set<String> EXTERNAL_NAMESPACES = Set.of("mythicmobs", "mcpets");
    private static final Set<String> EXTERNAL_METADATA = Set.of(
            "AlmPet", "MythicMob", "MythicMobType", "NPC", "CitizensNPC");
    private static final Set<String> EXTERNAL_SCOREBOARD_TAGS = Set.of(
            "mcpets", "mythicmob", "citizens_npc");
    private static final long WARNING_INTERVAL_MILLIS = 60_000L;
    private static final int MONITOR_PERIOD_TICKS = 5;
    private static final int MAX_RETRY_DELAY_CYCLES = 120;
    private static final int MODEL_REFRESH_CYCLES = 120;

    private final MyDog plugin;
    private final NamespacedKey managedKey;
    private final NamespacedKey nameDisplayKey;
    private final Map<UUID, NameDisplayState> nameDisplays = new HashMap<>();
    private BukkitTask monitorTask;
    private long monitorCycle;

    public CompatibilityManager(MyDog plugin) {
        this.plugin = plugin;
        this.managedKey = new NamespacedKey(plugin, "managed-dog");
        this.nameDisplayKey = new NamespacedKey(plugin, "name-display");
    }

    public void start() {
        if (monitorTask != null) monitorTask.cancel();
        monitorTask = plugin.getServer().getScheduler().runTaskTimer(
                plugin, this::monitorNameDisplays, MONITOR_PERIOD_TICKS, MONITOR_PERIOD_TICKS);
        plugin.getServer().getScheduler().runTask(plugin, this::initializeLoadedNames);
    }

    public void refreshLoadedNames() {
        if (monitorTask != null) initializeLoadedNames();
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

    public void applyNameDisplay(Wolf wolf, Component name, boolean onlyOnHover) {
        if (wolf == null || name == null) {
            plugin.getDiagnostics().warning("NAMETAG_INPUT_INVALID",
                    "İsim etiketi uygulanamadı; kurt veya isim bileşeni boş.",
                    Map.of("wolf", String.valueOf(wolf), "name", String.valueOf(name)));
            return;
        }
        markManaged(wolf);
        wolf.customName(name);
        ModelDetection models = detectModels(wolf);

        if (onlyOnHover && !models.modeled() && !wolf.isInvisible()) {
            wolf.setCustomNameVisible(false);
            removeNameDisplay(wolf);
            return;
        }

        if (onlyOnHover) {
            plugin.getDiagnostics().warningRateLimited("hover-fallback-" + wolf.getUniqueId(),
                    WARNING_INTERVAL_MILLIS, "NAMETAG_HOVER_FALLBACK",
                    "Model taban kurdu gizlediği için yalnızca bakınca gösterme yerine görünür TextDisplay kullanılıyor.",
                    nameContext(wolf, null, name, models, "hover-fallback"));
        }

        // Model eklentileri taban kurdu paket düzeyinde gizleyebilir. Bu nedenle isim etiketi
        // kurdun yolcusu yapılmaz; bağımsız bir display olarak sunucu tarafında takip edilir.
        wolf.setCustomNameVisible(false);
        try {
            TextDisplay display = ensureNameDisplay(wolf, name, models, "apply");
            plugin.getDiagnostics().infoRateLimited("display-applied-" + wolf.getUniqueId(),
                    WARNING_INTERVAL_MILLIS, "NAMETAG_APPLIED",
                    "Bağımsız isim etiketi uygulandı.", nameContext(wolf, display, name, models, "apply"));
        } catch (RuntimeException exception) {
            wolf.setCustomNameVisible(true);
            plugin.getDiagnostics().error("NAMETAG_APPLY_FAILED",
                    "TextDisplay oluşturulamadı; Vanilla isim görünürlüğü yedek olarak açıldı.",
                    nameContext(wolf, null, name, models, "fallback-vanilla"), exception);
        }
    }

    public void cleanup(Wolf wolf) {
        if (wolf == null) return;
        removeNameDisplay(wolf);
        wolf.getPersistentDataContainer().remove(managedKey);
        wolf.setCustomNameVisible(true);
    }

    public void shutdown() {
        if (monitorTask != null) {
            monitorTask.cancel();
            monitorTask = null;
        }
        nameDisplays.clear();
        plugin.getServer().getWorlds().forEach(world -> world.getEntitiesByClass(TextDisplay.class).stream()
                .filter(display -> display.getPersistentDataContainer()
                        .has(nameDisplayKey, PersistentDataType.STRING))
                .forEach(Entity::remove));
    }

    private TextDisplay ensureNameDisplay(Wolf wolf, Component name, ModelDetection models, String reason) {
        NameDisplayState state = nameDisplays.computeIfAbsent(wolf.getUniqueId(), ignored -> new NameDisplayState());
        if (!state.name.equals(name)) state.healthyCycles = 0;
        state.name = name;
        state.models = models;
        state.nextModelRefreshCycle = monitorCycle + MODEL_REFRESH_CYCLES;
        TextDisplay display = state.displayId == null ? null : loadedDisplay(state.displayId);
        if (display == null || display.getWorld() != wolf.getWorld()) {
            if (display != null) display.remove();
            display = spawnNameDisplay(wolf, name);
            state.displayId = display.getUniqueId();
            state.healthyCycles = 0;
            state.nextRetryCycle = monitorCycle + 2;
            plugin.getDiagnostics().info("NAMETAG_DISPLAY_CREATED",
                    "İsim TextDisplay varlığı oluşturuldu.", nameContext(wolf, display, name, models, reason));
        } else {
            configureNameDisplay(display, name);
            moveNameDisplay(wolf, display);
        }
        return display;
    }

    private TextDisplay spawnNameDisplay(Wolf wolf, Component name) {
        Location target = nameLocation(wolf);
        return wolf.getWorld().spawn(target, TextDisplay.class, display -> {
            display.getPersistentDataContainer().set(nameDisplayKey, PersistentDataType.STRING,
                    wolf.getUniqueId().toString());
            configureNameDisplay(display, name);
        });
    }

    private void configureNameDisplay(TextDisplay display, Component name) {
        if (display.getVehicle() != null) display.leaveVehicle();
        display.text(name);
        display.setBillboard(Display.Billboard.CENTER);
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setSeeThrough(true);
        display.setShadowed(true);
        display.setDefaultBackground(false);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setPersistent(false);
        display.setVisibleByDefault(true);
        display.setViewRange(32.0F);
        display.setTeleportDuration(MONITOR_PERIOD_TICKS);
    }

    private void monitorNameDisplays() {
        monitorCycle++;
        if (monitorCycle % MODEL_REFRESH_CYCLES == 0) initializeLoadedNames();
        for (var iterator = nameDisplays.entrySet().iterator(); iterator.hasNext();) {
            Map.Entry<UUID, NameDisplayState> entry = iterator.next();
            UUID wolfId = entry.getKey();
            NameDisplayState state = entry.getValue();
            if (!MyDog.getDogManager().isDog(wolfId)) {
                removeLoadedDisplay(state.displayId);
                iterator.remove();
                continue;
            }
            Entity entity = plugin.getServer().getEntity(wolfId);
            if (!(entity instanceof Wolf wolf) || !wolf.isValid()) continue;
            ModelDetection currentModels = state.models;
            if (monitorCycle >= state.nextModelRefreshCycle) {
                currentModels = detectModels(wolf);
                state.models = currentModels;
                state.nextModelRefreshCycle = monitorCycle + MODEL_REFRESH_CYCLES;
            }
            if (plugin.onlyShowNametagOnHover && !currentModels.modeled() && !wolf.isInvisible()) {
                removeLoadedDisplay(state.displayId);
                iterator.remove();
                continue;
            }

            TextDisplay display = state.displayId == null ? null : loadedDisplay(state.displayId);
            if (display == null || display.getWorld() != wolf.getWorld()) {
                state.healthyCycles = 0;
                state.lossCount++;
                plugin.getDiagnostics().warningRateLimited("display-missing-" + wolfId,
                        WARNING_INTERVAL_MILLIS, "NAMETAG_DISPLAY_MISSING",
                        "İsim display varlığı kayboldu; başka bir eklenti veya paket/varlık temizliği etkiliyor olabilir.",
                        nameContext(wolf, display, state.name, currentModels, "monitor-missing"));
                if (monitorCycle >= state.nextRetryCycle) {
                    try {
                        TextDisplay recreated = spawnNameDisplay(wolf, state.name);
                        state.displayId = recreated.getUniqueId();
                        int delay = 1 << Math.min(6, state.lossCount);
                        state.nextRetryCycle = monitorCycle + Math.min(MAX_RETRY_DELAY_CYCLES, delay);
                        plugin.getDiagnostics().info("NAMETAG_DISPLAY_RECREATED",
                                "Eksik isim display varlığı kontrollü biçimde yeniden oluşturuldu.",
                                nameContext(wolf, recreated, state.name, currentModels, "monitor-recreate"));
                    } catch (RuntimeException exception) {
                        state.nextRetryCycle = monitorCycle + MAX_RETRY_DELAY_CYCLES;
                        plugin.getDiagnostics().error("NAMETAG_RECREATE_FAILED",
                                "Eksik isim display varlığı yeniden oluşturulamadı.",
                                nameContext(wolf, null, state.name, currentModels, "monitor-recreate-failed"), exception);
                    }
                }
                continue;
            }

            boolean repaired = false;
            if (!state.name.equals(display.text())) {
                display.text(state.name);
                repaired = true;
            }
            if (display.getVehicle() != null) {
                display.leaveVehicle();
                repaired = true;
            }
            if (!display.isVisibleByDefault()) {
                display.setVisibleByDefault(true);
                repaired = true;
            }
            if (!state.name.equals(wolf.customName()) || wolf.isCustomNameVisible()) {
                wolf.customName(state.name);
                wolf.setCustomNameVisible(false);
                repaired = true;
            }
            if (!moveNameDisplay(wolf, display)) repaired = true;

            state.healthyCycles++;
            if (state.healthyCycles == 2) {
                plugin.getDiagnostics().info("NAMETAG_SERVER_STATE_HEALTHY",
                        "İsim etiketi sunucu tarafında geçerli, bağımsız ve takip ediliyor.",
                        nameContext(wolf, display, state.name, currentModels, "monitor-healthy"));
            }
            if (state.healthyCycles >= 12) state.lossCount = 0;
            if (repaired) {
                plugin.getDiagnostics().warningRateLimited("display-repaired-" + wolfId,
                        WARNING_INTERVAL_MILLIS, "NAMETAG_STATE_REPAIRED",
                        "İsim etiketi durumu beklenmedik biçimde değişti ve otomatik onarıldı.",
                        nameContext(wolf, display, state.name, currentModels, "monitor-repaired"));
            }
        }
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
                            "Yüklü bir MyDog kurdunun isim etiketi başlangıçta uygulanamadı.",
                            Map.of("wolfUuid", wolf.getUniqueId(), "world", world.getKey(),
                                    "location", location(wolf.getLocation())));
                }
            }
        }
        plugin.getDiagnostics().infoRateLimited("nametag-loaded-scan", 10 * 60_000L,
                "NAMETAG_STARTUP_SCAN",
                "Yüklü dünyalardaki MyDog isim etiketleri tarandı.",
                Map.of("loadedDogs", loadedDogs, "failedDogs", failedDogs));
    }

    private boolean moveNameDisplay(Wolf wolf, TextDisplay display) {
        Location target = nameLocation(wolf);
        if (display.getWorld() != target.getWorld()) return false;
        if (display.getLocation().distanceSquared(target) < 0.0004D) return true;
        boolean moved = display.teleport(target);
        if (!moved) {
            plugin.getDiagnostics().warningRateLimited("display-teleport-" + wolf.getUniqueId(),
                    WARNING_INTERVAL_MILLIS, "NAMETAG_TELEPORT_REJECTED",
                    "Paper isim display konum güncellemesini reddetti.",
                    nameContext(wolf, display, display.text(), detectModels(wolf), "teleport-rejected"));
        }
        return moved;
    }

    private Location nameLocation(Wolf wolf) {
        double offset = Math.max(plugin.nameDisplayHeight, wolf.getHeight() + 0.35D);
        return wolf.getLocation().add(0.0D, offset, 0.0D);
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

    private ModelDetection detectModels(Wolf wolf) {
        return new ModelDetection(isModelEngineEntity(wolf), isBetterModelEntity(wolf));
    }

    private boolean isModelEngineEntity(Wolf wolf) {
        Plugin modelEngine = enabledPlugin("ModelEngine");
        if (modelEngine == null) return false;
        try {
            Class<?> api = Class.forName("com.ticxo.modelengine.api.ModelEngineAPI", true,
                    modelEngine.getClass().getClassLoader());
            return (boolean) api.getMethod("isModeledEntity", UUID.class).invoke(null, wolf.getUniqueId());
        } catch (ReflectiveOperationException | LinkageError exception) {
            integrationFailure("ModelEngine", modelEngine, exception);
            return false;
        }
    }

    private boolean isBetterModelEntity(Wolf wolf) {
        Plugin betterModel = enabledPlugin("BetterModel");
        if (betterModel == null) return false;
        try {
            Class<?> api = Class.forName("kr.toxicity.model.api.BetterModel", true,
                    betterModel.getClass().getClassLoader());
            Object registry = api.getMethod("registry", UUID.class).invoke(null, wolf.getUniqueId());
            return registry != null && (!(registry instanceof java.util.Optional<?> optional) || optional.isPresent());
        } catch (ReflectiveOperationException | LinkageError exception) {
            integrationFailure("BetterModel", betterModel, exception);
            return false;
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

    private Map<String, Object> nameContext(Wolf wolf, TextDisplay display, Component name,
                                            ModelDetection models, String phase) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("phase", phase);
        context.put("wolfUuid", wolf.getUniqueId());
        context.put("world", wolf.getWorld().getKey());
        context.put("wolfLocation", location(wolf.getLocation()));
        context.put("wolfValid", wolf.isValid());
        context.put("wolfDead", wolf.isDead());
        context.put("wolfInvisible", wolf.isInvisible());
        context.put("wolfHeight", wolf.getHeight());
        context.put("wolfCustomNameVisible", wolf.isCustomNameVisible());
        context.put("wolfCustomName", MessageUtils.plain(wolf.customName()));
        context.put("expectedName", MessageUtils.plain(name));
        context.put("onlyShowOnHover", plugin.onlyShowNametagOnHover);
        context.put("configuredDisplayHeight", plugin.nameDisplayHeight);
        context.put("modelEngineDetected", models.modelEngine());
        context.put("betterModelDetected", models.betterModel());
        context.put("trackedPlayers", wolf.getTrackedBy().size());
        context.put("pdcKeys", wolf.getPersistentDataContainer().getKeys());
        List<String> metadata = new ArrayList<>();
        EXTERNAL_METADATA.stream().filter(wolf::hasMetadata).forEach(metadata::add);
        context.put("knownMetadata", metadata);
        context.put("scoreboardTags", wolf.getScoreboardTags());
        if (display == null) {
            context.put("display", "missing");
        } else {
            context.put("displayUuid", display.getUniqueId());
            context.put("displayValid", display.isValid());
            context.put("displayLocation", location(display.getLocation()));
            context.put("displayVehicle", display.getVehicle() == null ? "none" : display.getVehicle().getType());
            context.put("displayVisibleByDefault", display.isVisibleByDefault());
            context.put("displayText", MessageUtils.plain(display.text()));
            context.put("displayViewRange", display.getViewRange());
            context.put("displayTrackedPlayers", display.getTrackedBy().size());
        }
        context.put("diagnosticHint",
                "Sunucu durumu sağlıklı olduğu halde istemcide görünmüyorsa packet/model/resource-pack eklentilerini karşılaştırın.");
        return context;
    }

    private static String location(Location location) {
        return String.format(Locale.ROOT, "%.3f, %.3f, %.3f", location.getX(), location.getY(), location.getZ());
    }

    private TextDisplay loadedDisplay(UUID id) {
        Entity entity = plugin.getServer().getEntity(id);
        return entity instanceof TextDisplay display && display.isValid() ? display : null;
    }

    private void removeNameDisplay(Wolf wolf) {
        NameDisplayState state = nameDisplays.remove(wolf.getUniqueId());
        if (state != null) removeLoadedDisplay(state.displayId);
        // 1.0.1 yolcu tabanlı display'lerini yükseltme sırasında da temizle.
        for (Entity passenger : List.copyOf(wolf.getPassengers())) {
            if (passenger instanceof TextDisplay display
                    && display.getPersistentDataContainer().has(nameDisplayKey, PersistentDataType.STRING)) {
                display.remove();
            }
        }
    }

    private void removeLoadedDisplay(UUID displayId) {
        if (displayId == null) return;
        TextDisplay display = loadedDisplay(displayId);
        if (display != null) display.remove();
    }

    private static final class NameDisplayState {
        private UUID displayId;
        private Component name = Component.empty();
        private int lossCount;
        private int healthyCycles;
        private long nextRetryCycle;
        private ModelDetection models = new ModelDetection(false, false);
        private long nextModelRefreshCycle;
    }

    private record ModelDetection(boolean modelEngine, boolean betterModel) {
        private boolean modeled() {
            return modelEngine || betterModel;
        }
    }
}
