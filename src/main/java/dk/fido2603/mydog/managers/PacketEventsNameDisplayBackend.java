package dk.fido2603.mydog.managers;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Client-only marker armor stands: no Bukkit entity, tick, collision or server tracker is created. */
final class PacketEventsNameDisplayBackend implements NameDisplayPacketBackend {
    private static final double MOVE_EPSILON_SQUARED = 0.0004D;
    private static final byte INVISIBLE = 0x20;
    private static final byte ARMOR_STAND_MARKER = 0x10;

    private final PlayerManager players;
    private final String version;
    private final Map<UUID, FakeNameDisplay> displays = new HashMap<>();

    PacketEventsNameDisplayBackend() {
        var api = PacketEvents.getAPI();
        if (api == null || !api.isLoaded() || !api.isInitialized() || api.isTerminated()) {
            throw new IllegalStateException("PacketEvents API hazır değil");
        }
        this.players = api.getPlayerManager();
        this.version = api.getVersion().toString();
    }

    @Override
    public void sync(Wolf wolf, Component name, Location location) {
        FakeNameDisplay display = displays.computeIfAbsent(wolf.getUniqueId(), ignored ->
                new FakeNameDisplay(SpigotReflectionUtil.generateEntityId(wolf.getWorld()), UUID.randomUUID()));
        boolean renamed = !display.name.equals(name);
        boolean moved = display.worldId == null || !display.worldId.equals(location.getWorld().getUID())
                || distanceSquared(display, location) >= MOVE_EPSILON_SQUARED;

        Set<Player> tracked = wolf.getTrackedBy();
        for (var iterator = display.viewers.iterator(); iterator.hasNext();) {
            UUID viewerId = iterator.next();
            Player viewer = wolf.getServer().getPlayer(viewerId);
            if (viewer == null || !viewer.isOnline() || !tracked.contains(viewer)) {
                if (viewer != null && viewer.isOnline()) destroy(viewer, display.entityId);
                iterator.remove();
                continue;
            }
            if (renamed) metadata(viewer, display.entityId, name);
            if (moved) teleport(viewer, display.entityId, location);
        }

        for (Player viewer : tracked) {
            if (!viewer.isOnline() || !display.viewers.add(viewer.getUniqueId())) continue;
            spawn(viewer, display, location);
            metadata(viewer, display.entityId, name);
        }

        display.name = name;
        display.worldId = location.getWorld().getUID();
        display.x = location.getX();
        display.y = location.getY();
        display.z = location.getZ();
    }

    @Override
    public void remove(UUID wolfId) {
        FakeNameDisplay display = displays.remove(wolfId);
        if (display == null) return;
        for (UUID viewerId : display.viewers) {
            Player viewer = org.bukkit.Bukkit.getPlayer(viewerId);
            if (viewer != null && viewer.isOnline()) destroy(viewer, display.entityId);
        }
    }

    @Override
    public void resetViewer(UUID viewerId) {
        for (FakeNameDisplay display : displays.values()) display.viewers.remove(viewerId);
    }

    @Override
    public void shutdown() {
        for (UUID wolfId : List.copyOf(displays.keySet())) remove(wolfId);
        displays.clear();
    }

    @Override
    public String version() {
        return version;
    }

    private void spawn(Player viewer, FakeNameDisplay display, Location location) {
        players.sendPacketSilently(viewer, new WrapperPlayServerSpawnEntity(
                display.entityId, display.entityUuid, EntityTypes.ARMOR_STAND,
                SpigotConversionUtil.fromBukkitLocation(location), 0.0F, 0, null));
    }

    private void metadata(Player viewer, int entityId, Component name) {
        players.sendPacketSilently(viewer, new WrapperPlayServerEntityMetadata(entityId, List.of(
                new EntityData<>(0, EntityDataTypes.BYTE, INVISIBLE),
                new EntityData<>(2, EntityDataTypes.OPTIONAL_ADV_COMPONENT, Optional.of(name)),
                new EntityData<>(3, EntityDataTypes.BOOLEAN, true),
                new EntityData<>(4, EntityDataTypes.BOOLEAN, true),
                new EntityData<>(5, EntityDataTypes.BOOLEAN, true),
                new EntityData<>(15, EntityDataTypes.BYTE, ARMOR_STAND_MARKER)
        )));
    }

    private void teleport(Player viewer, int entityId, Location location) {
        players.sendPacketSilently(viewer, new WrapperPlayServerEntityTeleport(
                entityId, SpigotConversionUtil.fromBukkitLocation(location), false));
    }

    private void destroy(Player viewer, int entityId) {
        players.sendPacketSilently(viewer, new WrapperPlayServerDestroyEntities(entityId));
    }

    static double distanceSquared(double x, double y, double z, Location location) {
        double dx = x - location.getX();
        double dy = y - location.getY();
        double dz = z - location.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private static double distanceSquared(FakeNameDisplay display, Location location) {
        return distanceSquared(display.x, display.y, display.z, location);
    }

    private static final class FakeNameDisplay {
        private final int entityId;
        private final UUID entityUuid;
        private final Set<UUID> viewers = new HashSet<>();
        private Component name = Component.empty();
        private UUID worldId;
        private double x;
        private double y;
        private double z;

        private FakeNameDisplay(int entityId, UUID entityUuid) {
            this.entityId = entityId;
            this.entityUuid = entityUuid;
        }
    }
}
