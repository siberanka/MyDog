package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.utils.MessageUtils;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sittable;
import org.bukkit.entity.Tameable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TeleportationManager {
    private final MyDog plugin;

    public TeleportationManager(MyDog plugin) {
        this.plugin = plugin;
    }

    public void teleportEntities(List<Entity> entities, Location location, String reason) {
        if ("PlayerTeleport".equals(reason)) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> doTeleportEntities(entities, location), 3L);
        } else {
            doTeleportEntities(entities, location);
        }
    }

    public void doTeleportEntities(List<Entity> entities, Location requestedLocation) {
        if (entities == null || entities.isEmpty()) return;
        Map<java.util.UUID, Location> safeLocations = new HashMap<>();
        Set<java.util.UUID> failedOwners = new HashSet<>();
        for (Entity entity : List.copyOf(entities)) {
            if (!(entity instanceof Tameable tameable) || !(entity instanceof Sittable sittable)
                    || !entity.isValid() || entity.isDead() || sittable.isSitting()
                    || !(tameable.getOwner() instanceof Player owner) || !owner.isOnline()) {
                continue;
            }
            if (!owner.hasPermission("mydog.teleport")) continue;

            boolean dog = entity.getType() == EntityType.WOLF && MyDog.getDogManager().isDog(entity.getUniqueId());
            if (!dog && !plugin.teleportAllTameables) continue;
            if (!entity.getWorld().equals(owner.getWorld()) && !plugin.teleportOnWorldChange) continue;

            if (dog) {
                Dog storedDog = MyDog.getDogManager().getDog(entity.getUniqueId());
                if (storedDog != null) storedDog.saveDogLocation();
            }

            if (failedOwners.contains(owner.getUniqueId())) continue;
            Location sharedSafeLocation = safeLocations.get(owner.getUniqueId());
            if (sharedSafeLocation == null) {
                Location target = requestedLocation == null ? owner.getLocation() : requestedLocation.clone();
                sharedSafeLocation = findSafeLocation(target);
                if (sharedSafeLocation == null) {
                    owner.sendMessage(MessageUtils.legacy(
                            plugin.cannotTeleportTameableString.replace("{chatPrefix}", plugin.getChatPrefix())));
                    failedOwners.add(owner.getUniqueId());
                    continue;
                }
                if (!sharedSafeLocation.getChunk().isLoaded()) sharedSafeLocation.getChunk().load(true);
                safeLocations.put(owner.getUniqueId(), sharedSafeLocation);
            }

            if (entity.teleport(sharedSafeLocation)) {
                sittable.setSitting(false);
                if (dog) {
                    Dog storedDog = MyDog.getDogManager().getDog(entity.getUniqueId());
                    if (storedDog != null) {
                        storedDog.saveDogLocation();
                        storedDog.updateWolf();
                    }
                }
            }
        }
    }

    public boolean teleportDogToOwner(Dog dog, Player owner) {
        if (dog == null || owner == null || !owner.getUniqueId().equals(dog.getOwnerId())
                || !owner.hasPermission("mydog.teleport")) return false;
        Entity entity = dog.getWolf();
        if (!(entity instanceof org.bukkit.entity.Wolf wolf)) return false;
        Location safeLocation = findSafeLocation(owner.getLocation());
        if (safeLocation == null || !entity.teleport(safeLocation)) return false;
        wolf.setSitting(false);
        dog.saveDogLocation();
        dog.updateWolf();
        return true;
    }

    private Location findSafeLocation(Location origin) {
        World world = origin.getWorld();
        if (world == null) return null;

        int radius = plugin.expandedSearch ? 3 : 1;
        int baseY = Math.max(world.getMinHeight() + 1, Math.min(world.getMaxHeight() - 2, origin.getBlockY()));
        for (int yOffset = 0; yOffset <= 4; yOffset++) {
            for (int direction : new int[]{1, -1}) {
                int y = baseY + (yOffset * direction);
                if (y <= world.getMinHeight() || y >= world.getMaxHeight() - 1) continue;
                for (int x = -radius; x <= radius; x++) {
                    for (int z = -radius; z <= radius; z++) {
                        Location candidate = new Location(world,
                                origin.getBlockX() + x + 0.5D, y, origin.getBlockZ() + z + 0.5D,
                                origin.getYaw(), origin.getPitch());
                        if (isSafeLocation(candidate)) return candidate;
                    }
                }
            }
        }

        int surfaceY = world.getHighestBlockYAt(origin.getBlockX(), origin.getBlockZ()) + 1;
        Location surface = new Location(world, origin.getBlockX() + 0.5D, surfaceY,
                origin.getBlockZ() + 0.5D, origin.getYaw(), origin.getPitch());
        return isSafeLocation(surface) ? surface : null;
    }

    private boolean isSafeLocation(Location location) {
        Block feet = location.getBlock();
        Block head = feet.getRelative(BlockFace.UP);
        Block ground = feet.getRelative(BlockFace.DOWN);
        Material groundType = ground.getType();
        boolean safeGround = groundType.isSolid() || groundType == Material.WATER;
        boolean dangerous = groundType == Material.MAGMA_BLOCK || groundType == Material.CAMPFIRE
                || groundType == Material.SOUL_CAMPFIRE || groundType == Material.CACTUS;
        return feet.isPassable() && head.isPassable() && safeGround && !dangerous;
    }
}
