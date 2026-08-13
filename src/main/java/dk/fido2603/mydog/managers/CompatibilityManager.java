package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Wolf;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class CompatibilityManager {
    private static final Set<String> EXTERNAL_NAMESPACES = Set.of("mythicmobs", "mcpets");
    private static final Set<String> EXTERNAL_METADATA = Set.of(
            "AlmPet", "MythicMob", "MythicMobType", "NPC", "CitizensNPC");
    private static final Set<String> EXTERNAL_SCOREBOARD_TAGS = Set.of(
            "mcpets", "mythicmob", "citizens_npc");

    private final MyDog plugin;
    private final NamespacedKey managedKey;
    private final NamespacedKey nameDisplayKey;

    public CompatibilityManager(MyDog plugin) {
        this.plugin = plugin;
        this.managedKey = new NamespacedKey(plugin, "managed-dog");
        this.nameDisplayKey = new NamespacedKey(plugin, "name-display");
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
        markManaged(wolf);
        wolf.customName(name);
        boolean modeled = isModeled(wolf);
        wolf.setCustomNameVisible(!modeled && !onlyOnHover);
        if (!modeled) {
            removeNameDisplay(wolf);
            return;
        }

        TextDisplay display = findNameDisplay(wolf);
        if (display == null) {
            display = wolf.getWorld().spawn(wolf.getLocation(), TextDisplay.class, spawned -> {
                spawned.getPersistentDataContainer().set(nameDisplayKey, PersistentDataType.STRING,
                        wolf.getUniqueId().toString());
                spawned.setBillboard(Display.Billboard.CENTER);
                spawned.setSeeThrough(true);
                spawned.setShadowed(true);
                spawned.setGravity(false);
                spawned.setInvulnerable(true);
                spawned.setPersistent(false);
                spawned.setViewRange(32.0F);
            });
            wolf.addPassenger(display);
        }
        display.text(name);
        display.setVisibleByDefault(true);
    }

    public void cleanup(Wolf wolf) {
        if (wolf == null) return;
        removeNameDisplay(wolf);
        wolf.getPersistentDataContainer().remove(managedKey);
        wolf.setCustomNameVisible(true);
    }

    public void shutdown() {
        plugin.getServer().getWorlds().forEach(world -> world.getEntitiesByClass(TextDisplay.class).stream()
                .filter(display -> display.getPersistentDataContainer()
                        .has(nameDisplayKey, PersistentDataType.STRING))
                .forEach(Entity::remove));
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
        Plugin mythic = plugin.getServer().getPluginManager().getPlugin("MythicMobs");
        if (mythic == null || !mythic.isEnabled()) return false;
        try {
            Class<?> api = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            Object instance = api.getMethod("inst").invoke(null);
            Object manager = instance.getClass().getMethod("getMobManager").invoke(instance);
            try {
                return (boolean) manager.getClass().getMethod("isActiveMob", UUID.class).invoke(manager, entityId);
            } catch (NoSuchMethodException ignored) {
                Object result = manager.getClass().getMethod("getActiveMob", UUID.class).invoke(manager, entityId);
                return result instanceof java.util.Optional<?> optional && optional.isPresent();
            }
        } catch (ReflectiveOperationException | LinkageError exception) {
            plugin.logDebug("MythicMobs varlık denetimi kullanılamadı: " + exception.getClass().getSimpleName());
            return false;
        }
    }

    private int wildStackAmount(Wolf wolf) {
        Plugin stacker = plugin.getServer().getPluginManager().getPlugin("WildStacker");
        if (stacker == null || !stacker.isEnabled()) return 1;
        try {
            Class<?> api = Class.forName("com.bgsoftware.wildstacker.api.WildStackerAPI");
            Method amount = api.getMethod("getEntityAmount", org.bukkit.entity.LivingEntity.class);
            return Math.max(1, ((Number) amount.invoke(null, wolf)).intValue());
        } catch (ReflectiveOperationException | LinkageError exception) {
            plugin.logDebug("WildStacker varlık denetimi kullanılamadı: " + exception.getClass().getSimpleName());
            return 1;
        }
    }

    private boolean isModeled(Wolf wolf) {
        return isModelEngineEntity(wolf) || isBetterModelEntity(wolf);
    }

    private boolean isModelEngineEntity(Wolf wolf) {
        Plugin modelEngine = plugin.getServer().getPluginManager().getPlugin("ModelEngine");
        if (modelEngine == null || !modelEngine.isEnabled()) return false;
        try {
            Class<?> api = Class.forName("com.ticxo.modelengine.api.ModelEngineAPI");
            return (boolean) api.getMethod("isModeledEntity", UUID.class).invoke(null, wolf.getUniqueId());
        } catch (ReflectiveOperationException | LinkageError exception) {
            plugin.logDebug("ModelEngine model denetimi kullanılamadı: " + exception.getClass().getSimpleName());
            return false;
        }
    }

    private boolean isBetterModelEntity(Wolf wolf) {
        Plugin betterModel = plugin.getServer().getPluginManager().getPlugin("BetterModel");
        if (betterModel == null || !betterModel.isEnabled()) return false;
        try {
            Class<?> api = Class.forName("kr.toxicity.model.api.BetterModel");
            Object registry = api.getMethod("registry", UUID.class).invoke(null, wolf.getUniqueId());
            return registry != null && (!(registry instanceof java.util.Optional<?> optional) || optional.isPresent());
        } catch (ReflectiveOperationException | LinkageError exception) {
            plugin.logDebug("BetterModel model denetimi kullanılamadı: " + exception.getClass().getSimpleName());
            return false;
        }
    }

    private TextDisplay findNameDisplay(Wolf wolf) {
        for (Entity passenger : wolf.getPassengers()) {
            if (passenger instanceof TextDisplay display
                    && display.getPersistentDataContainer().has(nameDisplayKey, PersistentDataType.STRING)) {
                return display;
            }
        }
        return null;
    }

    private void removeNameDisplay(Wolf wolf) {
        TextDisplay display = findNameDisplay(wolf);
        if (display != null) display.remove();
    }
}
