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
    private final Set<UUID> activeSummons = new HashSet<>();
    private final Map<ChunkKey, TicketState> tickets = new HashMap<>();
    private final Map<ChunkKey, Set<PendingChunkLoad>> pendingChunkLoads = new HashMap<>();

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
        if (owner == null || callback == null || !owner.isOnline() || !owner.hasPermission("mydog.teleport")) {
            callback.accept(SummonResult.empty());
            return;
        }
        if (!activeSummons.add(owner.getUniqueId())) {
            callback.accept(SummonResult.alreadyRunningResult());
            return;
        }

        Location safeLocation = plugin.getTeleportPolicy().blocks(owner.getLocation())
                ? null : findSafeLocation(owner.getLocation());
        if (safeLocation == null || plugin.getTeleportPolicy().blocks(safeLocation)) {
            activeSummons.remove(owner.getUniqueId());
            callback.accept(SummonResult.noSafeLocationResult());
            return;
        }
        List<Dog> dogs = requestedDogs == null ? List.of()
                : List.copyOf(requestedDogs.subList(0, Math.min(requestedDogs.size(), MAX_DOGS_PER_SUMMON + 1)));
        SummonOperation operation = new SummonOperation(owner, dogs, safeLocation, callback);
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
        private List<SourceGroup> sourceGroups = List.of();
        private int groupIndex;
        private int teleported;
        private int blocked;
        private int failedLoads;
        private int chunkLoads;
        private boolean limitReached;
        private boolean prepared;
        private boolean completed;

        private SummonOperation(Player owner, List<Dog> dogs, Location safeLocation, Consumer<SummonResult> callback) {
            this.owner = owner;
            this.dogs = dogs;
            this.safeLocation = safeLocation;
            this.callback = callback;
        }

        private void continueOnMainThread() {
            if (completed) return;
            if (!plugin.isEnabled() || !owner.isOnline()) {
                finish();
                return;
            }
            if (!prepared) prepareSourceGroups();
            if (completed) return;
            while (groupIndex < sourceGroups.size()) {
                SourceGroup group = sourceGroups.get(groupIndex++);
                if (group.world.isChunkLoaded(group.chunkX, group.chunkZ)) {
                    awaitDogsInLoadedChunk(group, group.world.getChunkAt(group.chunkX, group.chunkZ));
                    return;
                }
                if (chunkLoads++ >= MAX_CHUNK_LOADS_PER_SUMMON) {
                    limitReached = true;
                    finish();
                    return;
                }
                loadOneChunk(group);
                return;
            }
            finish();
        }

        private void prepareSourceGroups() {
            prepared = true;
            Map<ChunkKey, SourceGroup> grouped = new LinkedHashMap<>();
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
                if (source == null || source.getWorld() == null || plugin.getTeleportPolicy().blocks(source)) {
                    blocked++;
                    continue;
                }
                World world = source.getWorld();
                int chunkX = source.getBlockX() >> 4;
                int chunkZ = source.getBlockZ() >> 4;
                ChunkKey key = new ChunkKey(world.getUID(), chunkX, chunkZ);
                grouped.computeIfAbsent(key, ignored -> new SourceGroup(world, chunkX, chunkZ)).dogs.add(dog);
            }
            sourceGroups = List.copyOf(grouped.values());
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
            activeSummons.remove(owner.getUniqueId());
            callback.accept(new SummonResult(teleported, blocked, failedLoads, limitReached, false, false));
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
            try {
                for (Dog dog : group.dogs) {
                    Wolf resolvedWolf = wolves.get(dog.getDogId());
                    if (resolvedWolf == null || !resolvedWolf.isValid()) resolvedWolf = dog.getWolf();
                    if (resolvedWolf == null || !resolvedWolf.isValid()) {
                        missing.add(dog.getDogId());
                        operation.failedLoads++;
                    } else if (operation.owner.isOnline()
                            && operation.owner.getUniqueId().equals(dog.getOwnerId())
                            && teleportLoadedDog(dog, resolvedWolf, operation.safeLocation)) {
                        operation.teleported++;
                    } else {
                        operation.blocked++;
                    }
                }
            } catch (RuntimeException exception) {
                operation.failedLoads += Math.max(1, group.dogs.size() - missing.size());
                plugin.getDiagnostics().error("TELEPORT_CHUNK_TRANSACTION_FAILED",
                        "Geçici chunk ticket işlemi veya köpekleri ışınlama başarısız oldu.", context(), exception);
            } finally {
                closeTicket();
            }
            if (!missing.isEmpty()) logStaleLocation(missing);
            operation.continueOnMainThread();
        }

        private void chunkLoadTimedOut() {
            if (!isCurrent() || gate.timeout() != ChunkEntityLoadGate.Outcome.TIMED_OUT) return;
            operation.failedLoads += group.dogs.size();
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
                operation.failedLoads += group.dogs.size();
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
            operation.failedLoads += group.dogs.size();
            plugin.getDiagnostics().error(code, message, context(), failure);
            finishFailure();
        }

        private void finishFailure() {
            cancelTimeout();
            unregister();
            closeTicket();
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
                    "chunkX", group.chunkX, "chunkZ", group.chunkZ);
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

        private SourceGroup(World world, int chunkX, int chunkZ) {
            this.world = world;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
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

    public record SummonResult(int teleported, int blocked, int failedLoads, boolean limitReached,
                               boolean alreadyRunning, boolean noSafeLocation) {
        private static SummonResult empty() {
            return new SummonResult(0, 0, 0, false, false, false);
        }

        private static SummonResult alreadyRunningResult() {
            return new SummonResult(0, 0, 0, false, true, false);
        }

        private static SummonResult noSafeLocationResult() {
            return new SummonResult(0, 0, 0, false, false, true);
        }
    }
}
