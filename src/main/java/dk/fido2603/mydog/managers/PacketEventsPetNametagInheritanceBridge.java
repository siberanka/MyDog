package dk.fido2603.mydog.managers;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import dk.fido2603.mydog.MyDog;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Prevents clients from inheriting an owner's scoreboard nametag visibility for tracked tameables.
 * Server-side ownership is never changed; only a non-empty owner UUID in outgoing metadata is removed.
 */
final class PacketEventsPetNametagInheritanceBridge extends PacketListenerAbstract
        implements PetNametagInheritanceBridge {
    private static final long WARNING_INTERVAL_MILLIS = 60_000L;

    private final MyDog plugin;
    private final Map<Integer, UUID> trackedEntities = new ConcurrentHashMap<>();
    private volatile boolean closed;

    PacketEventsPetNametagInheritanceBridge(MyDog plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
        var api = PacketEvents.getAPI();
        if (api == null || !api.isLoaded() || !api.isInitialized() || api.isTerminated()) {
            throw new IllegalStateException("PacketEvents API hazır değil");
        }
        api.getEventManager().registerListener(this);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (closed || event.getPacketType() != PacketType.Play.Server.ENTITY_METADATA) return;
        try {
            WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(event);
            if (!trackedEntities.containsKey(packet.getEntityId())) return;

            MetadataFilterResult filtered = filterOwnerUuid(packet.getEntityMetadata());
            if (filtered.removedEntries() == 0) return;
            if (filtered.metadata().isEmpty()) {
                event.setCancelled(true);
                return;
            }
            packet.setEntityMetadata(filtered.metadata());
            event.markForReEncode(true);
        } catch (RuntimeException | LinkageError exception) {
            plugin.getDiagnostics().errorRateLimited("pet-nametag-packet-filter", WARNING_INTERVAL_MILLIS,
                    "PET_NAMETAG_PACKET_FILTER_FAILED",
                    "Takip edilen petin sahip metadata alanı istemci paketinden ayrılamadı.",
                    Map.of("viewerUuid", event.getUser().getUUID(),
                            "packetType", String.valueOf(event.getPacketType())), exception);
        }
    }

    @Override
    public boolean track(Entity entity) {
        if (closed || entity == null || !entity.isValid()) return false;
        Integer ownerIndex = findOwnerUuidIndex(entity);
        if (ownerIndex == null) return false;
        int entityId = entity.getEntityId();
        UUID entityUuid = entity.getUniqueId();
        if (entityUuid.equals(trackedEntities.put(entityId, entityUuid))) return true;
        sendOwnerClearToCurrentViewers(entity, entityId, ownerIndex);
        return true;
    }

    @Override
    public boolean isTracked(Entity entity) {
        return entity != null && entity.getUniqueId().equals(trackedEntities.get(entity.getEntityId()));
    }

    @Override
    public void untrack(Entity entity) {
        if (entity == null) return;
        trackedEntities.remove(entity.getEntityId(), entity.getUniqueId());
    }

    @Override
    public boolean usable() {
        if (closed) return false;
        try {
            var api = PacketEvents.getAPI();
            return api != null && api.isLoaded() && api.isInitialized() && !api.isTerminated();
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        trackedEntities.clear();
        try {
            var api = PacketEvents.getAPI();
            if (api != null && !api.isTerminated()) api.getEventManager().unregisterListener(this);
        } catch (RuntimeException | LinkageError exception) {
            plugin.getDiagnostics().errorRateLimited("pet-nametag-filter-close", WARNING_INTERVAL_MILLIS,
                    "PET_NAMETAG_FILTER_CLOSE_FAILED",
                    "PacketEvents isim uyumluluğu dinleyicisi temiz biçimde kapatılamadı.",
                    Map.of("exceptionType", exception.getClass().getName()), exception);
        }
    }

    private void sendOwnerClearToCurrentViewers(Entity entity, int entityId, int ownerIndex) {
        try {
            Set<Player> viewers = Set.copyOf(entity.getTrackedBy());
            if (viewers.isEmpty()) return;
            var playerManager = PacketEvents.getAPI().getPlayerManager();
            for (Player viewer : viewers) {
                if (viewer == null || !viewer.isOnline()) continue;
                EntityData<Optional<UUID>> clearedOwner = new EntityData<>(
                        ownerIndex, EntityDataTypes.OPTIONAL_UUID, Optional.empty());
                WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(
                        entityId, List.of(clearedOwner));
                playerManager.sendPacketSilently(viewer, packet);
            }
        } catch (RuntimeException | LinkageError exception) {
            plugin.getDiagnostics().errorRateLimited("pet-owner-clear-" + entity.getUniqueId(),
                    WARNING_INTERVAL_MILLIS, "PET_NAMETAG_OWNER_CLEAR_FAILED",
                    "Peti zaten izleyen oyuncular için sahip metadata alanı temizlenemedi.",
                    Map.of("entityUuid", entity.getUniqueId(), "entityType", entity.getType(),
                            "world", entity.getWorld().getKey()), exception);
        }
    }

    private static Integer findOwnerUuidIndex(Entity entity) {
        for (EntityData<?> metadata : SpigotConversionUtil.getEntityMetadata(entity)) {
            if (metadata != null && metadata.getType() == EntityDataTypes.OPTIONAL_UUID) {
                return metadata.getIndex();
            }
        }
        return null;
    }

    static MetadataFilterResult filterOwnerUuid(List<EntityData<?>> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return new MetadataFilterResult(List.of(), 0);
        }
        List<EntityData<?>> filtered = new ArrayList<>(metadata.size());
        int removed = 0;
        for (EntityData<?> entry : metadata) {
            if (isNonEmptyOwnerUuid(entry)) {
                removed++;
            } else {
                filtered.add(entry);
            }
        }
        return removed == 0
                ? new MetadataFilterResult(metadata, 0)
                : new MetadataFilterResult(List.copyOf(filtered), removed);
    }

    private static boolean isNonEmptyOwnerUuid(EntityData<?> entry) {
        if (entry == null || entry.getType() != EntityDataTypes.OPTIONAL_UUID) return false;
        return isPresentOwnerUuidValue(entry.getValue());
    }

    static boolean isPresentOwnerUuidValue(Object value) {
        return value instanceof Optional<?> optional
                && optional.filter(UUID.class::isInstance).isPresent();
    }

    record MetadataFilterResult(List<EntityData<?>> metadata, int removedEntries) {
    }
}
