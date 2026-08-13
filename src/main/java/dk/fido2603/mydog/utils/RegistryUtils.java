package dk.fido2603.mydog.utils;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;

import java.util.Locale;

public final class RegistryUtils {
    private RegistryUtils() {
    }

    public static Attribute maxHealth() {
        return requiredAttribute("max_health", "generic.max_health");
    }

    public static Attribute attackDamage() {
        return requiredAttribute("attack_damage", "generic.attack_damage");
    }

    public static Sound sound(String configuredName) {
        String path = configuredName == null ? "entity.wolf.howl" : configuredName.trim().toLowerCase(Locale.ROOT);
        if (!path.contains(".")) path = path.replace('_', '.');
        if (path.startsWith("minecraft:")) path = path.substring("minecraft:".length());
        Sound sound = Registry.SOUNDS.get(NamespacedKey.minecraft(path));
        if (sound == null) sound = Registry.SOUNDS.get(NamespacedKey.minecraft("entity.wolf.howl"));
        if (sound == null) throw new IllegalStateException("Kurt uluması ses kaydı bulunamadı");
        return sound;
    }

    private static Attribute requiredAttribute(String currentKey, String legacyKey) {
        Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(currentKey));
        if (attribute == null) attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(legacyKey));
        if (attribute == null) throw new IllegalStateException("Minecraft attribute bulunamadı: " + currentKey);
        return attribute;
    }
}
