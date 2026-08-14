package dk.fido2603.mydog.listeners;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.managers.TeamProtectionManager;
import dk.fido2603.mydog.objects.Dog;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.projectiles.ProjectileSource;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Enforces the dog owner's live team policy for targeting, melee and projectile damage. */
public final class TeamCombatListener implements Listener {
    private final MyDog plugin;
    private final TeamProtectionManager protection;
    private final Set<UUID> pendingTargetClears = new HashSet<>();

    public TeamCombatListener(MyDog plugin, TeamProtectionManager protection) {
        this.plugin = plugin;
        this.protection = protection;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCombat(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Wolf wolf && event.getEntity() instanceof Player victim) {
            Dog dog = managedDog(wolf);
            if (dog != null && protection.preventsCombat(owner(dog), victim)) {
                event.setCancelled(true);
                clearPlayerTarget(wolf);
            }
            return;
        }

        Player attacker = attackingPlayer(event);
        if (attacker == null || !(event.getEntity() instanceof Wolf wolf)) return;
        Dog dog = managedDog(wolf);
        if (dog == null) return;

        OfflinePlayer owner = owner(dog);
        if (owner.getUniqueId().equals(attacker.getUniqueId())
                || protection.preventsCombat(attacker, owner)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerTarget(EntityTargetLivingEntityEvent event) {
        if (!(event.getEntity() instanceof Wolf wolf) || !(event.getTarget() instanceof Player target)) return;
        Dog dog = managedDog(wolf);
        if (dog != null && protection.preventsCombat(owner(dog), target)) {
            event.setCancelled(true);
        }
    }

    /** If any protection plugin cancels a dog hit, stop repeated pathfinding and cancelled hit attempts. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onCancelledDogDamage(EntityDamageByEntityEvent event) {
        if (!event.isCancelled() || !(event.getDamager() instanceof Wolf wolf)
                || !(event.getEntity() instanceof Player) || managedDog(wolf) == null) {
            return;
        }
        scheduleTargetClear(wolf);
    }

    private Dog managedDog(Wolf wolf) {
        return MyDog.getDogManager().getDog(wolf.getUniqueId());
    }

    private OfflinePlayer owner(Dog dog) {
        Player online = Bukkit.getPlayer(dog.getOwnerId());
        return online == null ? Bukkit.getOfflinePlayer(dog.getOwnerId()) : online;
    }

    private Player attackingPlayer(EntityDamageByEntityEvent event) {
        Entity causingEntity = event.getDamageSource().getCausingEntity();
        if (causingEntity instanceof Player player) return player;
        Entity damager = event.getDamager();
        if (damager instanceof Player player) return player;
        if (!(damager instanceof Projectile projectile)) return null;
        ProjectileSource shooter = projectile.getShooter();
        return shooter instanceof Player player ? player : null;
    }

    private void clearPlayerTarget(Wolf wolf) {
        if (wolf.getTarget() instanceof Player) wolf.setTarget(null);
    }

    private void scheduleTargetClear(Wolf wolf) {
        UUID wolfId = wolf.getUniqueId();
        if (!pendingTargetClears.add(wolfId)) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            try {
                if (wolf.isValid()) clearPlayerTarget(wolf);
            } finally {
                pendingTargetClears.remove(wolfId);
            }
        });
    }
}
