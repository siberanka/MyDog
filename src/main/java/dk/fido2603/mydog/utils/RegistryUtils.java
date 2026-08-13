package dk.fido2603.mydog.utils;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;


public final class RegistryUtils {
    private RegistryUtils() {
    }

    public static Attribute maxHealth() {
        return requiredAttribute("max_health", "generic.max_health");
    }

    public static Attribute attackDamage() {
        return requiredAttribute("attack_damage", "generic.attack_damage");
    }

    private static Attribute requiredAttribute(String currentKey, String legacyKey) {
        Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(currentKey));
        if (attribute == null) attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(legacyKey));
        if (attribute == null) throw new IllegalStateException("Minecraft attribute bulunamadı: " + currentKey);
        return attribute;
    }
}
