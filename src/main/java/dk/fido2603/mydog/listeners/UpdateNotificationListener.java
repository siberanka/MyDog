package dk.fido2603.mydog.listeners;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.update.UpdateChecker;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.UUID;

public final class UpdateNotificationListener implements Listener {
    private final MyDog plugin;

    public UpdateNotificationListener(MyDog plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!plugin.isUpdateCheckEnabled() || plugin.getUpdateChecker() == null
                || !event.getPlayer().hasPermission("mydog.update")) {
            return;
        }
        UpdateChecker.Result result = plugin.getUpdateChecker().getLastResult();
        if (result.checked()) {
            notifyIfNeeded(event.getPlayer().getUniqueId(), result);
            return;
        }
        UUID playerId = event.getPlayer().getUniqueId();
        plugin.getUpdateChecker().checkNow().thenAccept(completed -> {
            if (!plugin.isEnabled()) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> notifyIfNeeded(playerId, completed));
        });
    }

    private void notifyIfNeeded(UUID playerId, UpdateChecker.Result result) {
        var player = plugin.getServer().getPlayer(playerId);
        if (player != null && player.isOnline() && player.hasPermission("mydog.update") && result.updateAvailable()) {
            player.sendMessage(Component.text("[MyDog] ", NamedTextColor.GOLD)
                    .append(Component.text("Yeni sürüm hazır: " + result.latestVersion() + " — "
                            + UpdateChecker.RELEASES_URI, NamedTextColor.YELLOW)));
        }
    }
}
