package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import org.bukkit.entity.Player;

/** Bukkit's permission service is authoritative; Vault is only used for economy. */
public final class PermissionsManager {
    public PermissionsManager(MyDog plugin) {
        // Constructor retained for API compatibility with the plugin bootstrap.
    }

    public void load() {
        // No external permission adapter is required on modern Paper.
    }

    public boolean hasPermission(Player player, String node) {
        return player != null && player.hasPermission(node);
    }
}
