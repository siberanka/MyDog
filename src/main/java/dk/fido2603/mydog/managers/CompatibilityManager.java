package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.utils.MessageUtils;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Wolf;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.EventExecutor;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps MyDog ownership isolated from external mob systems and applies vanilla wolf names. */
public final class CompatibilityManager implements Listener {
    private static final Set<String> EXTERNAL_NAMESPACES = Set.of("mythicmobs", "mcpets");
    private static final Set<String> EXTERNAL_METADATA = Set.of(
            "AlmPet", "MythicMob", "MythicMobType", "NPC", "CitizensNPC");
    private static final Set<String> EXTERNAL_SCOREBOARD_TAGS = Set.of(
            "mcpets", "mythicmob", "citizens_npc");
    private static final long WARNING_INTERVAL_MILLIS = 60_000L;

    private final MyDog plugin;
    private final NamespacedKey managedKey;
    private final NamespacedKey legacyNameDisplayKey;
    private final Set<UUID> managedDogIds = ConcurrentHashMap.newKeySet();
    private final LoadedEntityIndex<Wolf> loadedDogs = new LoadedEntityIndex<>();
    private boolean legacyDisplayCleanupComplete;
    private PetNametagInheritanceBridge petNametagBridge;
    private Listener wildStackerListener;
    private boolean bridgeAllTamedPets;
    private boolean started;

    public CompatibilityManager(MyDog plugin) {
        this.plugin = plugin;
        this.managedKey = new NamespacedKey(plugin, "managed-dog");
        this.legacyNameDisplayKey = new NamespacedKey(plugin, "name-display");
    }

    public void start() {
        started = true;
        synchronizeManagedDogIds();
        reloadWildStackerProtection();
        reloadPetNametagBridge();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            removeLegacyNameDisplaysOnce();
            initializeLoadedNames();
        });
    }

    public void refreshLoadedNames() {
        if (!started) return;
        synchronizeManagedDogIds();
        reloadWildStackerProtection();
        reloadPetNametagBridge();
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
        managedDogIds.add(wolf.getUniqueId());
        loadedDogs.remember(wolf.getUniqueId(), wolf);
        wolf.getPersistentDataContainer().set(managedKey, PersistentDataType.BYTE, (byte) 1);
    }

    public boolean isManaged(Wolf wolf) {
        return wolf.getPersistentDataContainer().has(managedKey, PersistentDataType.BYTE);
    }

    public void forgetManaged(UUID entityId) {
        if (entityId == null) return;
        managedDogIds.remove(entityId);
        loadedDogs.forget(entityId);
    }

    /**
     * Resolves a loaded dog without scanning entities or loading chunks. Some
     * server forks can temporarily miss an entity in the server-wide UUID index,
     * so observed load events and each world's UUID index are safe fallbacks.
     */
    public Wolf resolveLoadedDog(UUID entityId) {
        if (entityId == null) return null;
        if (!Bukkit.isPrimaryThread()) {
            plugin.getDiagnostics().warningRateLimited("dog-lookup-async", WARNING_INTERVAL_MILLIS,
                    "DOG_ENTITY_LOOKUP_OFF_THREAD",
                    "Köpek entity çözümlemesi ana sunucu iş parçacığı dışında reddedildi.",
                    Map.of("wolfUuid", entityId, "thread", Thread.currentThread().getName()));
            return null;
        }

        Wolf indexed = loadedDogs.resolve(entityId, this::isUsableWolf);
        if (indexed != null) return indexed;

        Entity serverEntity = plugin.getServer().getEntity(entityId);
        if (serverEntity instanceof Wolf wolf && isUsableWolf(wolf)) {
            loadedDogs.remember(entityId, wolf);
            return wolf;
        }

        for (var world : plugin.getServer().getWorlds()) {
            Entity worldEntity = world.getEntity(entityId);
            if (!(worldEntity instanceof Wolf wolf) || !isUsableWolf(wolf)) continue;
            loadedDogs.remember(entityId, wolf);
            plugin.getDiagnostics().infoRateLimited("dog-world-index-" + entityId,
                    10 * 60_000L, "DOG_ENTITY_WORLD_INDEX_RECOVERED",
                    "Köpek, sunucu geneli UUID indeksinde bulunamadı ancak dünya indeksinden kurtarıldı.",
                    Map.of("wolfUuid", entityId, "world", world.getKey(),
                            "serverVersion", plugin.getServer().getMinecraftVersion()));
            return wolf;
        }
        return null;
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
            PetNametagInheritanceBridge bridge = petNametagBridge;
            if (bridge != null && !bridge.track(wolf)) {
                plugin.getDiagnostics().warningRateLimited("pet-owner-index-" + wolf.getUniqueId(),
                        WARNING_INTERVAL_MILLIS, "PET_NAMETAG_OWNER_INDEX_MISSING",
                        "Kurdun sahip metadata alanı bulunamadı; isim görünürlüğü uyumluluğu uygulanamadı.",
                        Map.of("wolfUuid", wolf.getUniqueId(), "world", wolf.getWorld().getKey(),
                                "serverVersion", plugin.getServer().getMinecraftVersion()));
            }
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
        PetNametagInheritanceBridge bridge = petNametagBridge;
        if (bridge != null) bridge.untrack(wolf);
        removeLegacyPassengerDisplays(wolf);
        managedDogIds.remove(wolf.getUniqueId());
        loadedDogs.forget(wolf.getUniqueId(), wolf);
        wolf.getPersistentDataContainer().remove(managedKey);
        wolf.setCustomNameVisible(true);
    }

    public void shutdown() {
        started = false;
        closeWildStackerProtection();
        managedDogIds.clear();
        loadedDogs.clear();
        closePetNametagBridge();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityTamed(EntityTameEvent event) {
        if (!bridgeAllTamedPets || !(event.getEntity() instanceof Tameable tameable) || !tameable.isTamed()) {
            return;
        }
        PetNametagInheritanceBridge bridge = petNametagBridge;
        if (bridge != null) bridge.track(event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntitiesLoaded(EntitiesLoadEvent event) {
        PetNametagInheritanceBridge bridge = petNametagBridge;
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Wolf wolf && isRegisteredMyDog(wolf)) {
                loadedDogs.remember(wolf.getUniqueId(), wolf);
            } else if (bridgeAllTamedPets && bridge != null
                    && entity instanceof Tameable tameable && tameable.isTamed()) {
                bridge.track(entity);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesUnloaded(EntitiesUnloadEvent event) {
        PetNametagInheritanceBridge bridge = petNametagBridge;
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Wolf wolf) loadedDogs.forget(wolf.getUniqueId(), wolf);
            if (bridge != null && (bridgeAllTamedPets || isRegisteredMyDog(entity))) bridge.untrack(entity);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityRemoved(EntityRemoveEvent event) {
        if (event.getEntity() instanceof Wolf wolf) {
            boolean registered = managedDogIds.contains(wolf.getUniqueId())
                    || MyDog.getDogManager().isDog(wolf.getUniqueId());
            if (registered && event.getCause() != EntityRemoveEvent.Cause.UNLOAD
                    && event.getCause() != EntityRemoveEvent.Cause.DEATH) {
                plugin.getDiagnostics().warningRateLimited("managed-dog-removed-" + wolf.getUniqueId(),
                        WARNING_INTERVAL_MILLIS, "MANAGED_DOG_ENTITY_REMOVED",
                        "Kayıtlı köpek unload/ölüm dışında bir nedenle dünyadan kaldırıldı; kalıcı entity verisi başka bir sistem tarafından silinmiş olabilir.",
                        Map.of("wolfUuid", wolf.getUniqueId(), "cause", event.getCause(),
                                "world", wolf.getWorld().getKey(), "chunkX", wolf.getLocation().getBlockX() >> 4,
                                "chunkZ", wolf.getLocation().getBlockZ() >> 4,
                                "valid", wolf.isValid(), "dead", wolf.isDead()));
            }
            loadedDogs.forget(wolf.getUniqueId(), wolf);
        }
        PetNametagInheritanceBridge bridge = petNametagBridge;
        if (bridge != null) bridge.untrack(event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onOwnerPetInteract(PlayerInteractEntityEvent event) {
        Entity entity = event.getRightClicked();
        if (!(entity instanceof Tameable tameable)) return;
        PetNametagInheritanceBridge bridge = petNametagBridge;
        UUID ownerId = tameable.getOwner() == null ? null : tameable.getOwner().getUniqueId();
        if (shouldCancelDuplicateOwnerInteraction(bridge != null && bridge.isTracked(entity),
                tameable.isTamed(), ownerId,
                event.getPlayer().getUniqueId(), event.getHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnabled(PluginEnableEvent event) {
        if (!started) return;
        if (isWildStacker(event.getPlugin())) reloadWildStackerProtection();
        if (!isPacketEvents(event.getPlugin())) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!started) return;
            reloadPetNametagBridge();
            initializeLoadedNames();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisabled(PluginDisableEvent event) {
        if (isWildStacker(event.getPlugin())) closeWildStackerProtection();
        if (isPacketEvents(event.getPlugin())) closePetNametagBridge();
    }

    private void synchronizeManagedDogIds() {
        managedDogIds.clear();
        for (Dog dog : MyDog.getDogManager().getDogs()) managedDogIds.add(dog.getDogId());
    }

    @SuppressWarnings("unchecked")
    private void reloadWildStackerProtection() {
        closeWildStackerProtection();
        Plugin dependency = enabledPlugin("WildStacker");
        if (dependency == null) return;
        try {
            Class<?> rawEvent = Class.forName("com.bgsoftware.wildstacker.api.events.EntityStackEvent", true,
                    dependency.getClass().getClassLoader());
            Class<? extends Event> eventClass = (Class<? extends Event>) rawEvent.asSubclass(Event.class);
            Listener listener = new Listener() { };
            EventExecutor executor = (ignored, event) -> preventWildStacking(event, dependency);
            plugin.getServer().getPluginManager().registerEvent(eventClass, listener, EventPriority.HIGHEST,
                    executor, plugin, true);
            wildStackerListener = listener;
        } catch (ReflectiveOperationException | LinkageError | ClassCastException exception) {
            integrationFailure("WildStacker", dependency, exception);
        }
    }

    private void closeWildStackerProtection() {
        if (wildStackerListener != null) HandlerList.unregisterAll(wildStackerListener);
        wildStackerListener = null;
    }

    private void preventWildStacking(Event event, Plugin dependency) {
        try {
            Object source = event.getClass().getMethod("getEntity").invoke(event);
            Object target = event.getClass().getMethod("getTarget").invoke(event);
            if (source == null || target == null) return;
            UUID sourceId = (UUID) source.getClass().getMethod("getUniqueId").invoke(source);
            UUID targetId = (UUID) target.getClass().getMethod("getUniqueId").invoke(target);
            if (ManagedEntityStackPolicy.shouldCancel(managedDogIds, sourceId, targetId)) {
                event.getClass().getMethod("setCancelled", boolean.class).invoke(event, true);
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException exception) {
            integrationFailure("WildStacker", dependency, exception);
        }
    }

    private boolean isWildStacker(Plugin candidate) {
        return candidate != null && candidate.getName().equalsIgnoreCase("WildStacker");
    }

    private void initializeLoadedNames() {
        List<Wolf> registeredDogs = new ArrayList<>();
        int additionalTamedPets = 0;
        PetNametagInheritanceBridge bridge = petNametagBridge;
        for (var world : plugin.getServer().getWorlds()) {
            for (Wolf wolf : world.getEntitiesByClass(Wolf.class)) {
                if (!MyDog.getDogManager().isDog(wolf.getUniqueId())) continue;
                this.loadedDogs.remember(wolf.getUniqueId(), wolf);
                registeredDogs.add(wolf);
            }
            if (bridgeAllTamedPets && bridge != null) {
                for (Tameable tameable : world.getEntitiesByClass(Tameable.class)) {
                    Entity entity = (Entity) tameable;
                    if (!tameable.isTamed() || isRegisteredMyDog(entity)) continue;
                    if (bridge.track(entity)) additionalTamedPets++;
                }
            }
        }
        int[] results = {0, 0};
        MyDog.getDogManager().runMutationBatch(() -> {
            for (Wolf wolf : registeredDogs) {
                Dog dog = MyDog.getDogManager().getDog(wolf.getUniqueId());
                if (dog != null && dog.saveDogLocation(wolf.getLocation())) results[0]++;
                if (dog == null || !dog.setDogCustomName()) {
                    results[1]++;
                    plugin.getDiagnostics().warningRateLimited("nametag-scan-failed-" + wolf.getUniqueId(),
                            WARNING_INTERVAL_MILLIS, "NAMETAG_STARTUP_APPLY_FAILED",
                            "Yüklü bir MyDog kurdunun Vanilla adı başlangıçta uygulanamadı.",
                            Map.of("wolfUuid", wolf.getUniqueId(), "world", wolf.getWorld().getKey()));
                }
            }
        });
        plugin.getDiagnostics().infoRateLimited("nametag-loaded-scan", 10 * 60_000L,
                "NAMETAG_STARTUP_SCAN", "Yüklü MyDog kurtlarının Vanilla adları yenilendi.",
                Map.of("loadedDogs", registeredDogs.size(), "failedDogs", results[1],
                        "indexedDogs", this.loadedDogs.size(),
                        "refreshedLocations", results[0],
                        "additionalTamedPets", additionalTamedPets,
                        "allTamedPets", bridgeAllTamedPets,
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

    private void reloadPetNametagBridge() {
        boolean enabled = plugin.isOwnerNametagInheritanceFixEnabled();
        boolean allTamedPets = plugin.isOwnerNametagInheritanceAllPetsEnabled();
        Plugin packetEvents = enabledPlugin("packetevents");
        if (!enabled || packetEvents == null) {
            closePetNametagBridge();
            if (enabled) {
                plugin.getDiagnostics().warningRateLimited("pet-nametag-filter-unavailable",
                        10 * 60_000L, "PET_NAMETAG_FILTER_UNAVAILABLE",
                        "PacketEvents bulunamadığı için pet isim görünürlüğü uyumluluğu etkinleştirilemedi.",
                        Map.of("dependency", "packetevents", "allTamedPets", allTamedPets));
            }
            return;
        }
        if (petNametagBridge != null && petNametagBridge.usable()
                && bridgeAllTamedPets == allTamedPets) {
            return;
        }
        closePetNametagBridge();
        try {
            petNametagBridge = new PacketEventsPetNametagInheritanceBridge(plugin);
            bridgeAllTamedPets = allTamedPets;
            plugin.getDiagnostics().info("PET_NAMETAG_FILTER_ENABLED",
                    "PacketEvents pet isim görünürlüğü uyumluluğu etkinleştirildi.",
                    Map.of("allTamedPets", allTamedPets,
                            "packetEventsVersion", packetEvents.getPluginMeta().getVersion()));
        } catch (RuntimeException | LinkageError exception) {
            closePetNametagBridge();
            plugin.getDiagnostics().errorRateLimited("pet-nametag-filter-start", WARNING_INTERVAL_MILLIS,
                    "PET_NAMETAG_FILTER_START_FAILED",
                    "PacketEvents pet isim görünürlüğü uyumluluğu başlatılamadı.",
                    Map.of("allTamedPets", allTamedPets,
                            "packetEventsVersion", packetEvents.getPluginMeta().getVersion()), exception);
        }
    }

    private void closePetNametagBridge() {
        PetNametagInheritanceBridge bridge = petNametagBridge;
        petNametagBridge = null;
        bridgeAllTamedPets = false;
        if (bridge != null) bridge.close();
    }

    private boolean isRegisteredMyDog(Entity entity) {
        return entity instanceof Wolf && MyDog.getDogManager().isDog(entity.getUniqueId());
    }

    private boolean isUsableWolf(Wolf wolf) {
        return wolf != null && wolf.isValid() && !wolf.isDead();
    }

    private boolean isPacketEvents(Plugin dependency) {
        return dependency != null && dependency.getName().equalsIgnoreCase("packetevents");
    }

    static boolean shouldCancelDuplicateOwnerInteraction(boolean ownerMetadataFiltered, boolean tamed,
                                                          UUID ownerId, UUID playerId, EquipmentSlot hand) {
        return ownerMetadataFiltered && hand == EquipmentSlot.OFF_HAND && tamed
                && ownerId != null && ownerId.equals(playerId);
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
