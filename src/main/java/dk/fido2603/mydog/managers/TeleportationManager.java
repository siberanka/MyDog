package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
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
import org.bukkit.entity.Wolf;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** On-demand pet teleportation with bounded asynchronous source-chunk loading and owned ticket cleanup. */
public final class TeleportationManager {
    private static final int MAX_DOGS_PER_SUMMON = 512;
    private static final int MAX_CHUNK_LOADS_PER_SUMMON = 64;
    private static final long CHUNK_LOAD_TIMEOUT_TICKS = 200L;
    private static final long ENTITY_LOAD_TIMEOUT_TICKS = 40L;
    private static final long TICKET_WATCHDOG_TICKS = 200L;

    private final MyDog plugin;
    private final ActiveOperationRegistry<SummonOperation> activeSummons = new ActiveOperationRegistry<>();
    private final Map<ChunkKey, TicketState> tickets = new HashMap<>();
    private final Map<ChunkKey, Set<PendingChunkLoad>> pendingChunkLoads = new HashMap<>();
    private final EntityRegionRecoveryService entityRecovery = new EntityRegionRecoveryService();

    public TeleportationManager(MyDog plugin) {
        this.plugin = plugin;
    }

    public void teleportEntities(List<Entity> entities, Location location, String reason) {
        if ("PlayerTeleport".equals(reason)) {
            plugin.getServer().getScheduler().runTaskLater(plugin,
                    () -> doTeleportEntities(entities, location, false), 3L);
        } else {
            doTeleportEntities(entities, location, "EntityUnload".equals(reason));
        }
    }

    public void doTeleportEntities(List<Entity> entities, Location requestedLocation) {
        doTeleportEntities(entities, requestedLocation, false);
    }

    private void doTeleportEntities(List<Entity> entities, Location requestedLocation,
                                    boolean sourceLocationAlreadySaved) {
        if (entities == null || entities.isEmpty()) return;
        TeleportPolicy policy = plugin.getTeleportPolicy();
        Map<UUID, Location> safeLocations = new HashMap<>();
        Set<UUID> failedOwners = new HashSet<>();
        for (Entity entity : List.copyOf(entities)) {
            if (!(entity instanceof Tameable tameable) || !(entity instanceof Sittable sittable)
                    || !entity.isValid() || entity.isDead() || sittable.isSitting()
                    || !(tameable.getOwner() instanceof Player owner) || !owner.isOnline()) continue;
            if (!owner.hasPermission("mydog.teleport") || policy.blocks(entity.getLocation())) continue;

            boolean dog = entity.getType() == EntityType.WOLF && MyDog.getDogManager().isDog(entity.getUniqueId());
            if (!dog && !plugin.teleportAllTameables) continue;
            if (!entity.getWorld().equals(owner.getWorld()) && !plugin.teleportOnWorldChange) continue;
            if (dog && !sourceLocationAlreadySaved) {
                Dog storedDog = MyDog.getDogManager().getDog(entity.getUniqueId());
                if (storedDog != null) storedDog.saveDogLocation();
            }

            if (failedOwners.contains(owner.getUniqueId())) continue;
            Location safeLocation = safeLocations.get(owner.getUniqueId());
            if (safeLocation == null) {
                Location target = requestedLocation == null ? owner.getLocation() : requestedLocation.clone();
                if (policy.blocks(target)) {
                    failedOwners.add(owner.getUniqueId());
                    continue;
                }
                safeLocation = findSafeLocation(target);
                if (safeLocation == null || policy.blocks(safeLocation)) {
                    MyDog.getLanguageManager().send(owner, "pet.teleport-no-safe-location");
                    failedOwners.add(owner.getUniqueId());
                    continue;
                }
                safeLocations.put(owner.getUniqueId(), safeLocation);
            }
            teleportLoadedEntity(entity, sittable, dog, safeLocation);
        }
    }

    public void summonDogs(Player owner, List<Dog> requestedDogs, Consumer<SummonResult> callback) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Köpek çağırma ana thread'de başlatılmalıdır");
        if (callback == null) throw new IllegalArgumentException("callback null olamaz");
        if (owner == null || !owner.isOnline() || !owner.hasPermission("mydog.teleport")) {
            callback.accept(SummonResult.empty());
            return;
        }
        SummonOperation active = activeSummons.get(owner.getUniqueId());
        if (active != null) {
            active.summonReadyDogsAgain(owner, requestedDogs, callback);
            return;
        }

        Location safeLocation = currentSafeLocation(owner);
        if (safeLocation == null) {
            callback.accept(SummonResult.noSafeLocationResult());
            return;
        }
        List<Dog> dogs = requestedDogs == null ? List.of()
                : List.copyOf(requestedDogs.subList(0, Math.min(requestedDogs.size(), MAX_DOGS_PER_SUMMON + 1)));
        SummonOperation operation = new SummonOperation(owner, dogs, safeLocation, callback);
        if (!activeSummons.start(owner.getUniqueId(), operation)) {
            SummonOperation current = activeSummons.get(owner.getUniqueId());
            if (current != null) current.summonReadyDogsAgain(owner, requestedDogs, callback);
            else callback.accept(SummonResult.alreadyRunningResult());
            return;
        }
        operation.continueOnMainThread();
    }

    /** Completes command-triggered source loads without polling the server entity registry. */
    public void onEntitiesLoaded(Chunk chunk, List<Entity> entities) {
        if (!Bukkit.isPrimaryThread() || chunk == null || entities == null) return;
        ChunkKey key = ChunkKey.of(chunk);
        Set<PendingChunkLoad> pending = pendingChunkLoads.get(key);
        if (pending == null || pending.isEmpty()) return;
        for (PendingChunkLoad load : List.copyOf(pending)) load.entitiesReady(entities);
    }

    /** Retained for internal callers that already know the entity is loaded. */
    public boolean teleportDogToOwner(Dog dog, Player owner) {
        if (dog == null || owner == null || !owner.getUniqueId().equals(dog.getOwnerId())
                || !owner.hasPermission("mydog.teleport")) return false;
        Wolf wolf = dog.getWolf();
        if (wolf == null || plugin.getTeleportPolicy().blocks(wolf.getLocation())
                || plugin.getTeleportPolicy().blocks(owner.getLocation())) return false;
        Location safeLocation = findSafeLocation(owner.getLocation());
        return safeLocation != null && !plugin.getTeleportPolicy().blocks(safeLocation)
                && teleportLoadedDog(dog, wolf, safeLocation);
    }

    public void shutdown() {
        if (!Bukkit.isPrimaryThread()) return;
        entityRecovery.close();
        Set<PendingChunkLoad> pending = new HashSet<>();
        for (Set<PendingChunkLoad> loads : pendingChunkLoads.values()) pending.addAll(loads);
        for (PendingChunkLoad load : pending) load.cancel();
        pendingChunkLoads.clear();
        for (TicketState state : List.copyOf(tickets.values())) releaseTicketState(state, true);
        tickets.clear();
        activeSummons.clear();
    }

    private boolean teleportLoadedDog(Dog dog, Wolf wolf, Location safeLocation) {
        if (!wolf.getUniqueId().equals(dog.getDogId()) || wolf.getOwner() == null
                || !dog.getOwnerId().equals(wolf.getOwner().getUniqueId())
                || !wolf.isValid() || wolf.isDead() || plugin.getTeleportPolicy().blocks(wolf.getLocation())
                || plugin.getTeleportPolicy().blocks(safeLocation)) return false;
        if (!wolf.teleport(safeLocation)) return false;
        wolf.setSitting(false);
        dog.saveDogLocation();
        dog.updateWolf();
        return true;
    }

    private Location currentSafeLocation(Player owner) {
        if (owner == null || !owner.isOnline()) return null;
        Location current = owner.getLocation();
        if (plugin.getTeleportPolicy().blocks(current)) return null;
        Location safe = findSafeLocation(current);
        return safe != null && !plugin.getTeleportPolicy().blocks(safe) ? safe : null;
    }

    private boolean teleportLoadedEntity(Entity entity, Sittable sittable, boolean dog, Location safeLocation) {
        if (!entity.teleport(safeLocation)) return false;
        sittable.setSitting(false);
        if (dog) {
            Dog storedDog = MyDog.getDogManager().getDog(entity.getUniqueId());
            if (storedDog != null) {
                storedDog.saveDogLocation();
                storedDog.updateWolf();
            }
        }
        return true;
    }

    private TicketLease acquireTicket(Chunk chunk, boolean initiallyLoaded) {
        ChunkKey key = new ChunkKey(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        TicketState state = tickets.get(key);
        if (state == null) {
            boolean added = chunk.addPluginChunkTicket(plugin);
            if (!added && !chunk.getPluginChunkTickets().contains(plugin)) {
                throw new IllegalStateException("Chunk ticket eklenemedi: " + key);
            }
            state = new TicketState(key, chunk, initiallyLoaded);
            tickets.put(key, state);
        }
        state.references++;
        TicketLease lease = new TicketLease(state);
        lease.watchdog = plugin.getServer().getScheduler().runTaskLater(plugin, lease::close, TICKET_WATCHDOG_TICKS);
        return lease;
    }

    private void closeLease(TicketLease lease) {
        if (!lease.closed.compareAndSet(false, true)) return;
        if (lease.watchdog != null) lease.watchdog.cancel();
        TicketState state = lease.state;
        if (--state.references > 0) return;
        tickets.remove(state.key, state);
        releaseTicketState(state, false);
    }

    private void releaseTicketState(TicketState state, boolean shutdown) {
        boolean removed = state.chunk.removePluginChunkTicket(plugin);
        if (!removed && state.chunk.getPluginChunkTickets().contains(plugin)) {
            plugin.getDiagnostics().error("TELEPORT_CHUNK_TICKET_RELEASE_FAILED",
                    "MyDog chunk ticket'ı kaldırılamadı.",
                    Map.of("world", state.chunk.getWorld().getName(), "chunkX", state.chunk.getX(),
                            "chunkZ", state.chunk.getZ(), "shutdown", shutdown), null);
            return;
        }
        if (!shutdown && !state.initiallyLoaded && plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!state.chunk.getPluginChunkTickets().contains(plugin) && state.chunk.isLoaded()) {
                    state.chunk.unload(false);
                }
            }, 1L);
        }
    }

    private void runOnMainThread(Runnable action) {
        if (!plugin.isEnabled()) return;
        if (Bukkit.isPrimaryThread()) action.run();
        else plugin.getServer().getScheduler().runTask(plugin, action);
    }

    private void persistRecoveredLocations(Map<UUID, EntityRegionRecoveryService.EntityLocation> found) {
        runOnMainThread(() -> {
            int refreshed = plugin.getDogManager().refreshRecoveredLocations(found);
            if (refreshed > 0) {
                plugin.getDiagnostics().infoRateLimited("entity-recovery-location-refresh", 30_000L,
                        "DOG_STORAGE_LOCATIONS_RECOVERED",
                        "Entity-region taramasında bulunan kayıtlı köpek konumları dogs.yml içinde tazelendi.",
                        Map.of("refreshedDogs", refreshed, "batchDogs", found.size()));
            }
        });
    }

    private static int[] regionBorder(World world) {
        org.bukkit.WorldBorder border = world.getWorldBorder();
        double half = border.getSize() / 2.0D;
        Location center = border.getCenter();
        int minimumChunkX = blockToChunk(center.getX() - half);
        int maximumChunkX = blockToChunk(center.getX() + half);
        int minimumChunkZ = blockToChunk(center.getZ() - half);
        int maximumChunkZ = blockToChunk(center.getZ() + half);
        return new int[]{Math.floorDiv(minimumChunkX, 32), Math.floorDiv(maximumChunkX, 32),
                Math.floorDiv(minimumChunkZ, 32), Math.floorDiv(maximumChunkZ, 32)};
    }

    private static int blockToChunk(double coordinate) {
        double chunk = Math.floor(coordinate / 16.0D);
        if (chunk <= Integer.MIN_VALUE) return Integer.MIN_VALUE;
        if (chunk >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) chunk;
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
                        Location candidate = new Location(world, origin.getBlockX() + x + 0.5D, y,
                                origin.getBlockZ() + z + 0.5D, origin.getYaw(), origin.getPitch());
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

    private final class SummonOperation {
        private final Player owner;
        private final List<Dog> dogs;
        private final Location safeLocation;
        private final Consumer<SummonResult> callback;
        private final Map<UUID, Location> lastSeenLocations = new HashMap<>();
        private final List<SourceGroup> sourceGroups = new ArrayList<>();
        private final Map<UUID, Dog> unresolvedDogs = new LinkedHashMap<>();
        private final Set<UUID> recoveredDogs = new HashSet<>();
        private final Set<UUID> busyDogs = new HashSet<>();
        private int groupIndex;
        private int teleported;
        private int recoveredTeleported;
        private int blocked;
        private int failedLoads;
        private int chunkLoads;
        private boolean limitReached;
        private boolean recoveryStarted;
        private boolean exhaustiveSearchStarted;
        private boolean recoveryComplete;
        private boolean chunkInFlight;
        private boolean prepared;
        private boolean completed;
        private EntityRegionRecoveryService.Subscription recoverySubscription;

        private SummonOperation(Player owner, List<Dog> dogs, Location safeLocation, Consumer<SummonResult> callback) {
            this.owner = owner;
            this.dogs = dogs;
            this.safeLocation = safeLocation;
            this.callback = callback;
        }

        private void summonReadyDogsAgain(Player requester, List<Dog> requestedDogs,
                                          Consumer<SummonResult> repeatCallback) {
            if (completed || requester == null
                    || !requester.isOnline() || !requester.getUniqueId().equals(owner.getUniqueId())
                    || !requester.hasPermission("mydog.teleport")) {
                repeatCallback.accept(SummonResult.repeatResult(0, 0, false, false, !completed));
                return;
            }
            Location destination = currentSafeLocation(requester);
            if (destination == null) {
                repeatCallback.accept(SummonResult.repeatResult(0, 0, false, true, true));
                return;
            }

            int repeatedTeleports = 0;
            int repeatedBlocked = 0;
            boolean repeatedLimitReached = false;
            int examined = 0;
            Set<UUID> seen = new HashSet<>();
            List<Dog> candidates = requestedDogs == null ? List.of() : requestedDogs;
            for (Dog dog : candidates) {
                if (examined++ >= MAX_DOGS_PER_SUMMON) {
                    repeatedLimitReached = true;
                    break;
                }
                if (dog == null || !seen.add(dog.getDogId())
                        || !requester.getUniqueId().equals(dog.getOwnerId())) {
                    repeatedBlocked++;
                    continue;
                }
                // The original operation owns queued/chunk-loading dogs. Reusing one here could
                // teleport and count the same entity twice when that callback completes.
                if (busyDogs.contains(dog.getDogId())) continue;
                Wolf loaded = dog.getWolf();
                if (loaded == null) continue;
                if (teleportLoadedDog(dog, loaded, destination)) {
                    unresolvedDogs.remove(dog.getDogId());
                    repeatedTeleports++;
                } else {
                    repeatedBlocked++;
                }
            }
            boolean continues = hasPendingWork();
            repeatCallback.accept(SummonResult.repeatResult(
                    repeatedTeleports, repeatedBlocked, repeatedLimitReached, false, continues));
            if (!continues) continueOnMainThread();
        }

        private boolean hasPendingWork() {
            return !completed && (chunkInFlight || !unresolvedDogs.isEmpty() || groupIndex < sourceGroups.size());
        }

        private void continueOnMainThread() {
            if (completed) return;
            if (!plugin.isEnabled() || !owner.isOnline()) {
                finish();
                return;
            }
            if (!prepared) {
                if (!recoveryStarted) beginRecovery();
                return;
            }
            if (completed || chunkInFlight) return;
            while (groupIndex < sourceGroups.size()) {
                SourceGroup group = sourceGroups.get(groupIndex++);
                if (group.world.isChunkLoaded(group.chunkX, group.chunkZ)) {
                    chunkInFlight = true;
                    awaitDogsInLoadedChunk(group, group.world.getChunkAt(group.chunkX, group.chunkZ));
                    return;
                }
                if (chunkLoads++ >= MAX_CHUNK_LOADS_PER_SUMMON) {
                    limitReached = true;
                    finish();
                    return;
                }
                chunkInFlight = true;
                loadOneChunk(group);
                return;
            }
            if (!exhaustiveSearchStarted) {
                if (unresolvedDogs.isEmpty()) {
                    recoveryComplete = true;
                    finish();
                } else {
                    beginExhaustiveSearch();
                }
                return;
            }
            if (unresolvedDogs.isEmpty() || recoveryComplete) finish();
        }

        private void beginRecovery() {
            recoveryStarted = true;
            int examined = 0;
            for (Dog dog : dogs) {
                if (examined++ >= MAX_DOGS_PER_SUMMON) {
                    limitReached = true;
                    break;
                }
                if (dog == null || !owner.getUniqueId().equals(dog.getOwnerId())) {
                    blocked++;
                    continue;
                }
                Wolf loaded = dog.getWolf();
                if (loaded != null) {
                    if (teleportLoadedDog(dog, loaded, safeLocation)) teleported++;
                    else blocked++;
                    continue;
                }
                Location source = dog.getDogLocation();
                if (source != null) lastSeenLocations.put(dog.getDogId(), source.clone());
                unresolvedDogs.put(dog.getDogId(), dog);
            }
            if (unresolvedDogs.isEmpty()) {
                recoveryComplete = true;
                prepared = true;
                continueOnMainThread();
                return;
            }

            Map<ChunkKey, SourceGroup> savedGroups = new LinkedHashMap<>();
            for (Dog dog : unresolvedDogs.values()) {
                Location source = lastSeenLocations.get(dog.getDogId());
                if (source == null || source.getWorld() == null || plugin.getTeleportPolicy().blocks(source)) continue;
                int chunkX = source.getBlockX() >> 4;
                int chunkZ = source.getBlockZ() >> 4;
                ChunkKey key = new ChunkKey(source.getWorld().getUID(), chunkX, chunkZ);
                SourceGroup group = savedGroups.computeIfAbsent(key,
                        ignored -> new SourceGroup(source.getWorld(), chunkX, chunkZ, false));
                group.dogs.add(dog);
            }
            sourceGroups.addAll(savedGroups.values());
            for (SourceGroup group : savedGroups.values()) {
                for (Dog dog : group.dogs) busyDogs.add(dog.getDogId());
            }
            prepared = true;
            continueOnMainThread();
        }

        private void beginExhaustiveSearch() {
            exhaustiveSearchStarted = true;
            Map<UUID, UUID> registeredOwners = plugin.getDogManager().registeredDogOwnersSnapshot();
            List<Dog> allDogs = plugin.getDogManager().getDogs();
            List<EntityRegionRecoveryService.WorldSource> worlds = recoveryWorlds(allDogs);
            MyDog.getLanguageManager().send(owner, "command.comehere-search-started",
                    "count", unresolvedDogs.size());
            recoverySubscription = entityRecovery.search(registeredOwners, Set.copyOf(unresolvedDogs.keySet()), worlds,
                    plugin.getEntityRecoverySettings(), TeleportationManager.this::persistRecoveredLocations,
                    new EntityRegionRecoveryService.Listener() {
                        @Override
                        public void onFound(Map<UUID, EntityRegionRecoveryService.EntityLocation> found) {
                            runOnMainThread(() -> acceptRecovered(found));
                        }

                        @Override
                        public void onComplete(EntityRegionRecoveryService.Result result) {
                            runOnMainThread(() -> completeRecovery(result));
                        }
                    });
        }

        private List<EntityRegionRecoveryService.WorldSource> recoveryWorlds(List<Dog> allDogs) {
            Map<UUID, World> orderedWorlds = new LinkedHashMap<>();
            for (Dog dog : unresolvedDogs.values()) {
                Location location = lastSeenLocations.get(dog.getDogId());
                if (location == null || location.getWorld() == null) continue;
                World world = location.getWorld();
                if (!plugin.getTeleportPolicy().blocksWorld(world.getName())) orderedWorlds.putIfAbsent(world.getUID(), world);
            }
            for (World world : plugin.getServer().getWorlds()) {
                if (!plugin.getTeleportPolicy().blocksWorld(world.getName())) orderedWorlds.putIfAbsent(world.getUID(), world);
            }

            Map<UUID, Location> allLastSeen = new LinkedHashMap<>(lastSeenLocations);
            for (Dog dog : allDogs) {
                if (dog == null || allLastSeen.containsKey(dog.getDogId())) continue;
                Location location = dog.getDogLocation();
                if (location != null && location.getWorld() != null) allLastSeen.put(dog.getDogId(), location.clone());
            }

            List<EntityRegionRecoveryService.WorldSource> sources = new ArrayList<>();
            for (World world : orderedWorlds.values()) {
                Set<EntityRegionRecoveryService.RegionCoordinate> preferred = new HashSet<>();
                for (Location location : allLastSeen.values()) {
                    if (location.getWorld() == null || !world.getUID().equals(location.getWorld().getUID())) continue;
                    preferred.add(new EntityRegionRecoveryService.RegionCoordinate(
                            (location.getBlockX() >> 4) >> 5, (location.getBlockZ() >> 4) >> 5));
                }
                int[] border = regionBorder(world);
                sources.add(new EntityRegionRecoveryService.WorldSource(world.getUID(), world.getName(),
                        world.getWorldFolder().toPath().toAbsolutePath().normalize().resolve("entities"), preferred,
                        border[0], border[1], border[2], border[3]));
            }
            return List.copyOf(sources);
        }

        private void acceptRecovered(Map<UUID, EntityRegionRecoveryService.EntityLocation> found) {
            if (completed || found == null || found.isEmpty()) return;
            Map<ChunkKey, SourceGroup> grouped = new LinkedHashMap<>();
            for (Map.Entry<UUID, EntityRegionRecoveryService.EntityLocation> entry : found.entrySet()) {
                Dog dog = unresolvedDogs.remove(entry.getKey());
                if (dog == null) continue;
                EntityRegionRecoveryService.EntityLocation recovered = entry.getValue();
                World world = recovered == null ? null : plugin.getServer().getWorld(recovered.worldId());
                if (world == null || plugin.getTeleportPolicy().blocksWorld(world.getName())) {
                    blocked++;
                    continue;
                }
                ChunkKey key = new ChunkKey(world.getUID(), recovered.chunkX(), recovered.chunkZ());
                SourceGroup group = grouped.get(key);
                if (group == null) {
                    group = new SourceGroup(world, recovered.chunkX(), recovered.chunkZ(), true);
                    grouped.put(key, group);
                }
                group.dogs.add(dog);
                recoveredDogs.add(dog.getDogId());
                busyDogs.add(dog.getDogId());
            }
            sourceGroups.addAll(grouped.values());
            continueOnMainThread();
        }

        private void completeRecovery(EntityRegionRecoveryService.Result result) {
            if (completed) return;
            recoveryComplete = true;
            logRecovery(result, unresolvedDogs.size() + recoveredDogs.size());
            continueOnMainThread();
        }

        private void logRecovery(EntityRegionRecoveryService.Result result, int requested) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("playerUuid", owner.getUniqueId());
            details.put("requestedDogs", requested);
            details.put("foundDogs", result.locations().size());
            details.put("foundWolfUuids", result.locations().keySet().stream().limit(32).toList());
            details.put("worldsExamined", result.worldsExamined());
            details.put("regionFilesExamined", result.regionFilesExamined());
            details.put("chunksExamined", result.chunksExamined());
            details.put("compressedBytes", result.compressedBytes());
            details.put("decompressedBytes", result.decompressedBytes());
            details.put("malformedChunks", result.malformedChunks());
            details.put("unsupportedCompressionChunks", result.unsupportedCompressionChunks());
            details.put("elapsedMillis", result.elapsedMillis());
            details.put("limitReached", result.limitReached());
            details.put("saturated", result.saturated());
            details.put("cancelled", result.cancelled());
            if (result.failure() != null) {
                plugin.getDiagnostics().errorRateLimited("entity-region-recovery-failed", 60_000L,
                        "TELEPORT_ENTITY_REGION_RECOVERY_FAILED",
                        "Salt-okunur entity-region kurtarma işlemi tamamlanamadı.",
                        details, result.failure());
            } else if (result.saturated()) {
                plugin.getDiagnostics().warningRateLimited("entity-region-recovery-limited", 60_000L,
                        "TELEPORT_ENTITY_REGION_RECOVERY_LIMITED",
                        "Paylaşılan entity-region kurtarma işçisi yeni aramayı kabul edemedi.",
                        details);
            } else if (!result.cancelled()) {
                plugin.getDiagnostics().infoRateLimited("entity-region-recovery-" + owner.getUniqueId(), 60_000L,
                        "TELEPORT_ENTITY_REGION_RECOVERY_SUCCESS",
                        "Sınırsız kapsamlı, oran sınırlı entity-region taraması tamamlandı.", details);
            }
        }

        private void loadOneChunk(SourceGroup group) {
            PendingChunkLoad pending = registerPending(group, false);
            if (pending == null) return;
            pending.timeout = plugin.getServer().getScheduler().runTaskLater(plugin,
                    pending::chunkLoadTimedOut, CHUNK_LOAD_TIMEOUT_TICKS);

            group.world.getChunkAtAsync(group.chunkX, group.chunkZ, false)
                    .whenComplete((chunk, failure) -> runOnMainThread(() -> {
                if (!pending.isCurrent()) return;
                if (failure != null || chunk == null) {
                    pending.chunkLoadFailed(failure);
                    return;
                }
                pending.chunkReady(chunk);
            }));
        }

        private void awaitDogsInLoadedChunk(SourceGroup group, Chunk chunk) {
            PendingChunkLoad pending = registerPending(group, true);
            if (pending == null) return;
            pending.chunkReady(chunk);
            pending.entitiesReady(Arrays.asList(chunk.getEntities()));
        }

        private PendingChunkLoad registerPending(SourceGroup group, boolean initiallyLoaded) {
            PendingChunkLoad pending = new PendingChunkLoad(this, group, initiallyLoaded);
            pendingChunkLoads.computeIfAbsent(group.key(), ignored -> new HashSet<>()).add(pending);
            return pending;
        }

        private void finish() {
            if (completed) return;
            completed = true;
            if (recoverySubscription != null) {
                recoverySubscription.close();
                recoverySubscription = null;
            }
            activeSummons.finish(owner.getUniqueId(), this);
            callback.accept(new SummonResult(teleported, recoveredTeleported, blocked,
                    failedLoads, limitReached, false, false, false));
        }
    }

    private final class PendingChunkLoad {
        private final SummonOperation operation;
        private final SourceGroup group;
        private final boolean initiallyLoaded;
        private final ChunkEntityLoadGate gate = new ChunkEntityLoadGate();
        private final Map<UUID, Wolf> wolves = new HashMap<>();
        private BukkitTask timeout;
        private BukkitTask completionTask;
        private TicketLease lease;
        private Chunk chunk;

        private PendingChunkLoad(SummonOperation operation, SourceGroup group, boolean initiallyLoaded) {
            this.operation = operation;
            this.group = group;
            this.initiallyLoaded = initiallyLoaded;
        }

        private boolean matches(Chunk loadedChunk) {
            return group.world.getUID().equals(loadedChunk.getWorld().getUID())
                    && group.chunkX == loadedChunk.getX() && group.chunkZ == loadedChunk.getZ();
        }

        private boolean isCurrent() {
            Set<PendingChunkLoad> loads = pendingChunkLoads.get(group.key());
            return loads != null && loads.contains(this) && !gate.isTerminal();
        }

        private void chunkReady(Chunk loadedChunk) {
            if (!isCurrent() || !matches(loadedChunk)) return;
            cancelTimeout();
            chunk = loadedChunk;
            try {
                lease = acquireTicket(loadedChunk, initiallyLoaded);
            } catch (RuntimeException exception) {
                fail("TELEPORT_CHUNK_TRANSACTION_FAILED",
                        "Geçici chunk ticket işlemi başlatılamadı.", exception);
                return;
            }
            timeout = plugin.getServer().getScheduler().runTaskLater(plugin,
                    this::entityLoadTimedOut, ENTITY_LOAD_TIMEOUT_TICKS);
            if (gate.chunkReady() == ChunkEntityLoadGate.Outcome.READY) {
                scheduleCompletion();
                return;
            }
            for (Dog dog : group.dogs) {
                Wolf registered = dog.getWolf();
                if (registered == null) registered = findWolf(loadedChunk, dog.getDogId());
                if (registered != null) wolves.put(dog.getDogId(), registered);
            }
        }

        private void entitiesReady(List<Entity> loadedEntities) {
            if (!isCurrent()) return;
            for (Entity entity : loadedEntities) {
                if (entity instanceof Wolf loadedWolf) wolves.put(loadedWolf.getUniqueId(), loadedWolf);
            }
            if (gate.entityReady() == ChunkEntityLoadGate.Outcome.READY) scheduleCompletion();
        }

        private void scheduleCompletion() {
            if (completionTask != null || !isRegistered()) return;
            cancelTimeout();
            // EntitiesLoadEvent exposes entities while they are being added. Mutate the wolf next tick,
            // after both load signals completed, instead of teleporting from inside the load event.
            completionTask = plugin.getServer().getScheduler().runTaskLater(plugin, this::complete, 1L);
        }

        private void complete() {
            if (!isRegistered()) return;
            completionTask = null;
            cancelTimeout();
            unregister();
            List<UUID> missing = new ArrayList<>();
            int recoveredBefore = operation.recoveredTeleported;
            Location destination = currentSafeLocation(operation.owner);
            try {
                for (Dog dog : group.dogs) {
                    Wolf resolvedWolf = wolves.get(dog.getDogId());
                    if (resolvedWolf == null || !resolvedWolf.isValid()) resolvedWolf = dog.getWolf();
                    if (resolvedWolf == null || !resolvedWolf.isValid()) {
                        missing.add(dog.getDogId());
                        if (group.regionRecovered) operation.failedLoads++;
                    } else if (operation.owner.isOnline()
                            && operation.owner.getUniqueId().equals(dog.getOwnerId())
                            && destination != null
                            && teleportLoadedDog(dog, resolvedWolf, destination)) {
                        operation.unresolvedDogs.remove(dog.getDogId());
                        operation.teleported++;
                        if (group.regionRecovered) operation.recoveredTeleported++;
                    } else {
                        operation.unresolvedDogs.remove(dog.getDogId());
                        operation.blocked++;
                    }
                }
            } catch (RuntimeException exception) {
                if (group.regionRecovered) {
                    operation.failedLoads += Math.max(1, group.dogs.size() - missing.size());
                }
                plugin.getDiagnostics().error("TELEPORT_CHUNK_TRANSACTION_FAILED",
                        "Geçici chunk ticket işlemi veya köpekleri ışınlama başarısız oldu.", context(), exception);
            } finally {
                for (Dog dog : group.dogs) operation.busyDogs.remove(dog.getDogId());
                closeTicket();
            }
            if (!missing.isEmpty()) logStaleLocation(missing);
            int newlyRecovered = operation.recoveredTeleported - recoveredBefore;
            if (newlyRecovered > 0 && operation.owner.isOnline()) {
                MyDog.getLanguageManager().send(operation.owner, "command.comehere-recovered-success",
                        "count", newlyRecovered);
            }
            operation.chunkInFlight = false;
            operation.continueOnMainThread();
        }

        private void chunkLoadTimedOut() {
            if (!isCurrent() || gate.timeout() != ChunkEntityLoadGate.Outcome.TIMED_OUT) return;
            if (group.regionRecovered) operation.failedLoads += group.dogs.size();
            plugin.getDiagnostics().warning("TELEPORT_CHUNK_LOAD_TIMEOUT",
                    "Köpekleri çağırmak için kaynak chunk zamanında yüklenmedi.", context());
            finishFailure();
        }

        private void entityLoadTimedOut() {
            if (!isCurrent() || gate.timeout() != ChunkEntityLoadGate.Outcome.TIMED_OUT) return;
            Map<String, Object> details = new HashMap<>(context());
            details.put("entityWaitTicks", ENTITY_LOAD_TIMEOUT_TICKS);
            details.put("chunkEntityCount", chunk == null ? -1 : chunk.getEntities().length);
            plugin.getDiagnostics().warning("TELEPORT_ENTITY_LOAD_TIMEOUT",
                    "Kaynak chunk yüklendi ancak entity yükleme olayı zamanında alınamadı; güvenli anlık görüntü kullanılıyor.", details);
            if (chunk != null && chunk.isLoaded()) {
                for (Entity entity : chunk.getEntities()) {
                    if (entity instanceof Wolf loadedWolf) wolves.put(loadedWolf.getUniqueId(), loadedWolf);
                }
                complete();
            } else {
                if (group.regionRecovered) operation.failedLoads += group.dogs.size();
                finishFailure();
            }
        }

        private void chunkLoadFailed(Throwable failure) {
            fail("TELEPORT_CHUNK_LOAD_FAILED",
                    "Köpek çağırma için kaynak chunk yüklenemedi.", failure);
        }

        private void fail(String code, String message, Throwable failure) {
            if (!isCurrent()) return;
            gate.cancel();
            if (group.regionRecovered) operation.failedLoads += group.dogs.size();
            plugin.getDiagnostics().error(code, message, context(), failure);
            finishFailure();
        }

        private void finishFailure() {
            cancelTimeout();
            unregister();
            for (Dog dog : group.dogs) operation.busyDogs.remove(dog.getDogId());
            closeTicket();
            operation.chunkInFlight = false;
            operation.continueOnMainThread();
        }

        private void cancel() {
            gate.cancel();
            cancelTimeout();
            if (completionTask != null) {
                completionTask.cancel();
                completionTask = null;
            }
            unregister();
            for (Dog dog : group.dogs) operation.busyDogs.remove(dog.getDogId());
            closeTicket();
        }

        private boolean isRegistered() {
            Set<PendingChunkLoad> loads = pendingChunkLoads.get(group.key());
            return loads != null && loads.contains(this);
        }

        private void unregister() {
            Set<PendingChunkLoad> loads = pendingChunkLoads.get(group.key());
            if (loads == null) return;
            loads.remove(this);
            if (loads.isEmpty()) pendingChunkLoads.remove(group.key());
        }

        private void cancelTimeout() {
            if (timeout != null) {
                timeout.cancel();
                timeout = null;
            }
        }

        private void closeTicket() {
            if (lease != null) {
                lease.close();
                lease = null;
            }
        }

        private Map<String, Object> context() {
            return Map.of("playerUuid", operation.owner.getUniqueId(),
                    "wolfUuids", group.dogs.stream().map(Dog::getDogId).toList(),
                    "dogCount", group.dogs.size(), "world", group.world.getName(),
                    "chunkX", group.chunkX, "chunkZ", group.chunkZ,
                    "source", group.regionRecovered ? "ENTITY_REGION" : "LAST_SEEN");
        }

        private void logStaleLocation(List<UUID> missing) {
            Map<String, Object> details = new HashMap<>(context());
            details.put("missingWolfUuids", List.copyOf(missing));
            details.put("chunkEntityCount", chunk == null ? -1 : chunk.getEntities().length);
            details.put("chunkEntities", summarizeEntities(chunk));
            plugin.getDiagnostics().warning("TELEPORT_STALE_DOG_LOCATION",
                    "Kayıtlı kaynak chunk yüklendi ancak köpek UUID kayıtları bu chunk'ta yok. "
                            + "LastSeen konumu eski olabilir veya entity başka bir eklenti tarafından kaldırılmış olabilir.",
                    details);
        }
    }

    private static final class SourceGroup {
        private final World world;
        private final int chunkX;
        private final int chunkZ;
        private final List<Dog> dogs = new ArrayList<>();
        private boolean regionRecovered;

        private SourceGroup(World world, int chunkX, int chunkZ, boolean regionRecovered) {
            this.world = world;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.regionRecovered = regionRecovered;
        }

        private ChunkKey key() {
            return new ChunkKey(world.getUID(), chunkX, chunkZ);
        }
    }

    private static List<String> summarizeEntities(Chunk chunk) {
        if (chunk == null) return List.of();
        Entity[] entities = chunk.getEntities();
        List<String> summary = new ArrayList<>();
        for (Entity entity : entities) {
            if (summary.size() >= 16) {
                summary.add("..." + (entities.length - summary.size()) + " more");
                break;
            }
            summary.add(entity.getType() + ":" + entity.getUniqueId());
        }
        return List.copyOf(summary);
    }

    private static Wolf findWolf(Chunk chunk, UUID wolfUuid) {
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Wolf found && found.getUniqueId().equals(wolfUuid)) return found;
        }
        return null;
    }

    private record ChunkKey(UUID world, int x, int z) {
        private static ChunkKey of(Chunk chunk) {
            return new ChunkKey(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        }
    }

    private static final class TicketState {
        private final ChunkKey key;
        private final Chunk chunk;
        private final boolean initiallyLoaded;
        private int references;

        private TicketState(ChunkKey key, Chunk chunk, boolean initiallyLoaded) {
            this.key = key;
            this.chunk = chunk;
            this.initiallyLoaded = initiallyLoaded;
        }
    }

    private final class TicketLease implements AutoCloseable {
        private final TicketState state;
        private final AtomicBoolean closed = new AtomicBoolean();
        private BukkitTask watchdog;

        private TicketLease(TicketState state) {
            this.state = state;
        }

        @Override
        public void close() {
            closeLease(this);
        }
    }

    public record SummonResult(int teleported, int recoveredTeleported, int blocked, int failedLoads, boolean limitReached,
                               boolean alreadyRunning, boolean noSafeLocation, boolean searchContinues) {
        private static SummonResult empty() {
            return new SummonResult(0, 0, 0, 0, false, false, false, false);
        }

        private static SummonResult alreadyRunningResult() {
            return new SummonResult(0, 0, 0, 0, false, true, false, false);
        }

        private static SummonResult noSafeLocationResult() {
            return new SummonResult(0, 0, 0, 0, false, false, true, false);
        }

        private static SummonResult repeatResult(int teleported, int blocked, boolean limitReached,
                                                 boolean noSafeLocation, boolean searchContinues) {
            return new SummonResult(teleported, 0, blocked, 0,
                    limitReached, false, noSafeLocation, searchContinues);
        }
    }
}
