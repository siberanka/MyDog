package dk.fido2603.mydog.managers;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Read-only, shared recovery for UUIDs stored in modern world/entities region files.
 * No Bukkit object is accessed by the worker and no world file is ever modified.
 */
final class EntityRegionRecoveryService implements AutoCloseable {
    private static final AtomicInteger THREAD_SEQUENCE = new AtomicInteger();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "MyDog-entity-recovery-" + THREAD_SEQUENCE.incrementAndGet());
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private final Object monitor = new Object();
    private ActiveScan activeScan;
    private volatile boolean closed;

    Subscription search(Map<UUID, UUID> registeredOwners, Set<UUID> requestedIds, List<WorldSource> worlds,
                        EntityRecoverySettings settings, Consumer<Map<UUID, EntityLocation>> globalFound,
                        Listener listener) {
        Map<UUID, UUID> targets = registeredOwners == null ? Map.of() : Map.copyOf(registeredOwners);
        Set<UUID> requested = requestedIds == null ? Set.of() : Set.copyOf(requestedIds);
        List<WorldSource> sources = worlds == null ? List.of() : List.copyOf(worlds);
        EntityRecoverySettings effectiveSettings = settings == null ? EntityRecoverySettings.DEFAULTS : settings;
        Listener effectiveListener = listener == null ? Listener.NOOP : listener;
        Subscriber subscriber = new Subscriber(requested, effectiveListener);
        ActiveScan scan;
        Map<UUID, EntityLocation> replay;
        boolean start = false;
        synchronized (monitor) {
            if (closed) {
                effectiveListener.onComplete(Result.cancelledResult());
                return Subscription.closed();
            }
            if (targets.isEmpty() || sources.isEmpty() || requested.isEmpty()) {
                effectiveListener.onComplete(Result.empty());
                return Subscription.closed();
            }
            scan = activeScan;
            if (scan == null) {
                scan = new ActiveScan(targets, sources, effectiveSettings,
                        globalFound == null ? ignored -> { } : globalFound);
                activeScan = scan;
                start = true;
            }
            scan.subscribers.add(subscriber);
            replay = matching(scan.locations, requested);
        }
        if (!replay.isEmpty()) safeFound(effectiveListener, replay);
        if (start) submit(scan);
        return new Subscription(this, subscriber);
    }

    private void submit(ActiveScan scan) {
        try {
            executor.execute(() -> {
                Result result;
                try {
                    result = EntityRegionScanner.scan(scan.targets, scan.sources, scan.settings,
                            () -> closed || Thread.currentThread().isInterrupted(), batch -> publish(scan, batch));
                } catch (Throwable failure) {
                    result = Result.failed(failure);
                }
                complete(scan, result);
            });
        } catch (RejectedExecutionException rejected) {
            complete(scan, Result.saturatedResult());
        }
    }

    private void publish(ActiveScan scan, Map<UUID, EntityLocation> batch) {
        if (batch == null || batch.isEmpty() || closed) return;
        List<Subscriber> subscribers;
        synchronized (monitor) {
            if (activeScan != scan) return;
            scan.locations.putAll(batch);
            subscribers = List.copyOf(scan.subscribers);
        }
        try {
            scan.globalFound.accept(Map.copyOf(batch));
        } catch (RuntimeException ignored) {
            // A diagnostic/persistence callback must never terminate the read-only scan.
        }
        for (Subscriber subscriber : subscribers) {
            if (subscriber.closed) continue;
            Map<UUID, EntityLocation> matches = matching(batch, subscriber.requested);
            if (!matches.isEmpty()) safeFound(subscriber.listener, matches);
        }
    }

    private void complete(ActiveScan scan, Result result) {
        List<Subscriber> subscribers;
        synchronized (monitor) {
            if (activeScan != scan) return;
            activeScan = null;
            subscribers = List.copyOf(scan.subscribers);
            scan.subscribers.clear();
        }
        for (Subscriber subscriber : subscribers) {
            if (!subscriber.closed) safeComplete(subscriber.listener, result);
        }
    }

    private static Map<UUID, EntityLocation> matching(Map<UUID, EntityLocation> candidates, Set<UUID> requested) {
        if (candidates.isEmpty() || requested.isEmpty()) return Map.of();
        Map<UUID, EntityLocation> matches = new LinkedHashMap<>();
        for (UUID id : requested) {
            EntityLocation location = candidates.get(id);
            if (location != null) matches.put(id, location);
        }
        return Map.copyOf(matches);
    }

    private static void safeFound(Listener listener, Map<UUID, EntityLocation> found) {
        try {
            listener.onFound(found);
        } catch (RuntimeException ignored) {
            // Listener isolation keeps other waiting players and the shared scan alive.
        }
    }

    private static void safeComplete(Listener listener, Result result) {
        try {
            listener.onComplete(result);
        } catch (RuntimeException ignored) {
            // Completion isolation keeps shutdown and other subscribers deterministic.
        }
    }

    private void unsubscribe(Subscriber subscriber) {
        synchronized (monitor) {
            subscriber.closed = true;
            if (activeScan != null) activeScan.subscribers.remove(subscriber);
        }
    }

    @Override
    public void close() {
        List<Subscriber> subscribers = List.of();
        synchronized (monitor) {
            if (closed) return;
            closed = true;
            if (activeScan != null) {
                subscribers = List.copyOf(activeScan.subscribers);
                activeScan.subscribers.clear();
                activeScan = null;
            }
        }
        executor.shutdownNow();
        executor.getQueue().clear();
        for (Subscriber subscriber : subscribers) safeComplete(subscriber.listener, Result.cancelledResult());
    }

    interface Listener {
        Listener NOOP = new Listener() {
            @Override public void onFound(Map<UUID, EntityLocation> found) { }
            @Override public void onComplete(Result result) { }
        };

        void onFound(Map<UUID, EntityLocation> found);
        void onComplete(Result result);
    }

    static final class Subscription implements AutoCloseable {
        private final EntityRegionRecoveryService service;
        private final Subscriber subscriber;

        private Subscription(EntityRegionRecoveryService service, Subscriber subscriber) {
            this.service = service;
            this.subscriber = subscriber;
        }

        private static Subscription closed() {
            return new Subscription(null, null);
        }

        @Override
        public void close() {
            if (service != null && subscriber != null) service.unsubscribe(subscriber);
        }
    }

    private static final class Subscriber {
        private final Set<UUID> requested;
        private final Listener listener;
        private boolean closed;

        private Subscriber(Set<UUID> requested, Listener listener) {
            this.requested = requested;
            this.listener = listener;
        }
    }

    private static final class ActiveScan {
        private final Map<UUID, UUID> targets;
        private final List<WorldSource> sources;
        private final EntityRecoverySettings settings;
        private final Consumer<Map<UUID, EntityLocation>> globalFound;
        private final Map<UUID, EntityLocation> locations = new LinkedHashMap<>();
        private final List<Subscriber> subscribers = new ArrayList<>();

        private ActiveScan(Map<UUID, UUID> targets, List<WorldSource> sources,
                           EntityRecoverySettings settings, Consumer<Map<UUID, EntityLocation>> globalFound) {
            this.targets = targets;
            this.sources = sources;
            this.settings = settings;
            this.globalFound = globalFound;
        }
    }

    record RegionCoordinate(int x, int z) {
    }

    record WorldSource(UUID worldId, String worldName, Path entitiesDirectory,
                       Set<RegionCoordinate> preferredRegions,
                       int minimumRegionX, int maximumRegionX, int minimumRegionZ, int maximumRegionZ) {
        WorldSource {
            preferredRegions = preferredRegions == null ? Set.of() : Set.copyOf(preferredRegions);
        }

        WorldSource(UUID worldId, String worldName, Path entitiesDirectory,
                    Set<RegionCoordinate> preferredRegions) {
            this(worldId, worldName, entitiesDirectory, preferredRegions,
                    Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }

        boolean contains(int regionX, int regionZ) {
            return regionX >= minimumRegionX && regionX <= maximumRegionX
                    && regionZ >= minimumRegionZ && regionZ <= maximumRegionZ;
        }
    }

    record EntityLocation(UUID worldId, String worldName, int chunkX, int chunkZ) {
    }

    record Result(Map<UUID, EntityLocation> locations, int worldsExamined, long regionFilesExamined,
                  long chunksExamined, long compressedBytes, long decompressedBytes, int malformedChunks,
                  int unsupportedCompressionChunks, long elapsedMillis, boolean limitReached,
                  boolean saturated, boolean cancelled, Throwable failure) {
        Result {
            locations = locations == null ? Map.of() : Map.copyOf(locations);
        }

        static Result empty() {
            return new Result(Map.of(), 0, 0, 0L, 0L, 0L, 0, 0, 0L, false, false, false, null);
        }

        static Result saturatedResult() {
            return new Result(Map.of(), 0, 0, 0L, 0L, 0L, 0, 0, 0L, false, true, false, null);
        }

        static Result failed(Throwable failure) {
            return new Result(Map.of(), 0, 0, 0L, 0L, 0L, 0, 0, 0L, false, false, false, failure);
        }

        static Result cancelledResult() {
            return new Result(Map.of(), 0, 0, 0L, 0L, 0L, 0, 0, 0L, false, false, true, null);
        }
    }
}

/** Package-private scanner separated from the executor so corrupt/budget cases are unit-testable. */
final class EntityRegionScanner {
    private static final Pattern REGION_FILE = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.mca$");
    private static final int SECTOR_BYTES = 4096;
    private static final int LOCATION_HEADER_BYTES = 4096;
    private static final int REGION_SLOTS = 1024;
    private static final int MAX_COMPRESSED_CHUNK_BYTES = 8 * 1024 * 1024;
    private static final int MAX_DECOMPRESSED_CHUNK_BYTES = 16 * 1024 * 1024;
    private static final int MAX_NBT_DEPTH = 64;
    private static final int MAX_NBT_NODES = 250_000;
    private static final int MAX_LIST_ELEMENTS = 100_000;
    private static final int MAX_ARRAY_BYTES = 16 * 1024 * 1024;

    private EntityRegionScanner() {
    }

    static EntityRegionRecoveryService.Result scan(Map<UUID, UUID> registeredOwners,
                                                     List<EntityRegionRecoveryService.WorldSource> sources,
                                                     EntityRecoverySettings settings,
                                                     BooleanSupplier cancelled,
                                                     Consumer<Map<UUID, EntityRegionRecoveryService.EntityLocation>> observer) {
        long started = System.nanoTime();
        ScanProgress progress = new ScanProgress(settings, started, cancelled);
        Map<UUID, EntityRegionRecoveryService.EntityLocation> found = new LinkedHashMap<>();
        Map<UUID, UUID> remaining = new HashMap<>(registeredOwners);
        int worldsExamined = 0;

        for (EntityRegionRecoveryService.WorldSource source : sources) {
            if (remaining.isEmpty() || !progress.canContinue()) break;
            worldsExamined++;
            Set<EntityRegionRecoveryService.RegionCoordinate> visited = new HashSet<>();
            for (EntityRegionRecoveryService.RegionCoordinate preferred : source.preferredRegions()) {
                if (remaining.isEmpty() || !progress.canContinue()) break;
                if (!source.contains(preferred.x(), preferred.z()) || !visited.add(preferred)) continue;
                Path path = source.entitiesDirectory().resolve(
                        "r." + preferred.x() + "." + preferred.z() + ".mca").normalize();
                if (!path.getParent().equals(source.entitiesDirectory().normalize())
                        || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                scanRegion(new RegionPath(path, preferred.x(), preferred.z()), source,
                        remaining, found, progress, observer);
                progress.pauseAfterRegion();
            }
            scanRemainingRegions(source, visited, remaining, found, progress, observer);
        }

        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return new EntityRegionRecoveryService.Result(found, worldsExamined, progress.regionFilesExamined,
                progress.chunksExamined, progress.compressedBytes, progress.decompressedBytes,
                progress.malformedChunks, progress.unsupportedCompressionChunks, elapsed, false,
                false, !progress.canContinue(), null);
    }

    private static void scanRemainingRegions(EntityRegionRecoveryService.WorldSource source,
                                             Set<EntityRegionRecoveryService.RegionCoordinate> visited,
                                             Map<UUID, UUID> remaining,
                                             Map<UUID, EntityRegionRecoveryService.EntityLocation> found,
                                             ScanProgress progress,
                                             Consumer<Map<UUID, EntityRegionRecoveryService.EntityLocation>> observer) {
        Path directory = source.entitiesDirectory();
        if (directory == null || !Files.isDirectory(directory)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                if (remaining.isEmpty() || !progress.canContinue()) break;
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                Matcher matcher = REGION_FILE.matcher(path.getFileName().toString());
                if (!matcher.matches()) continue;
                try {
                    int regionX = Integer.parseInt(matcher.group(1));
                    int regionZ = Integer.parseInt(matcher.group(2));
                    EntityRegionRecoveryService.RegionCoordinate coordinate =
                            new EntityRegionRecoveryService.RegionCoordinate(regionX, regionZ);
                    if (!source.contains(regionX, regionZ) || !visited.add(coordinate)) continue;
                    scanRegion(new RegionPath(path, regionX, regionZ), source,
                            remaining, found, progress, observer);
                    progress.pauseAfterRegion();
                } catch (NumberFormatException ignored) {
                    progress.malformedChunks++;
                }
            }
        } catch (IOException | SecurityException failure) {
            progress.malformedChunks++;
        }
    }

    private static void scanRegion(RegionPath region, EntityRegionRecoveryService.WorldSource source,
                                   Map<UUID, UUID> remaining,
                                   Map<UUID, EntityRegionRecoveryService.EntityLocation> found,
                                   ScanProgress progress,
                                   Consumer<Map<UUID, EntityRegionRecoveryService.EntityLocation>> observer) {
        progress.regionFilesExamined++;
        Map<UUID, EntityRegionRecoveryService.EntityLocation> batch = new LinkedHashMap<>();
        try (FileChannel channel = FileChannel.open(region.path(), StandardOpenOption.READ)) {
            long fileSize = channel.size();
            if (fileSize < LOCATION_HEADER_BYTES * 2L) return;
            if (!progress.beforeCompressedRead(LOCATION_HEADER_BYTES)) return;
            ByteBuffer locations = ByteBuffer.allocate(LOCATION_HEADER_BYTES);
            if (!readFully(channel, locations, 0L)) return;
            locations.flip();
            for (int slot = 0; slot < REGION_SLOTS && !remaining.isEmpty() && progress.canContinue(); slot++) {
                int packed = locations.getInt();
                if (packed == 0) continue;
                progress.chunksExamined++;
                int sectorOffset = packed >>> 8;
                int sectorCount = packed & 0xff;
                if (sectorOffset < 2 || sectorCount < 1) {
                    progress.malformedChunks++;
                    continue;
                }
                long offset = (long) sectorOffset * SECTOR_BYTES;
                if (offset + 5L > fileSize) {
                    progress.malformedChunks++;
                    continue;
                }
                ByteBuffer header = ByteBuffer.allocate(5);
                if (!readFully(channel, header, offset)) {
                    progress.malformedChunks++;
                    continue;
                }
                header.flip();
                int storedLength = header.getInt();
                int compressionWithFlags = Byte.toUnsignedInt(header.get());
                boolean external = (compressionWithFlags & 0x80) != 0;
                int compression = compressionWithFlags & 0x7f;
                int payloadLength = storedLength - 1;
                int chunkX = safeChunkCoordinate(region.x(), slot & 31);
                int chunkZ = safeChunkCoordinate(region.z(), slot >>> 5);
                if (chunkX == Integer.MIN_VALUE || chunkZ == Integer.MIN_VALUE || payloadLength < 0) {
                    progress.malformedChunks++;
                    continue;
                }
                long compressedLength = external ? externalLength(region.path().getParent(), chunkX, chunkZ)
                        : payloadLength;
                if (compressedLength < 0) {
                    progress.malformedChunks++;
                    continue;
                }
                if (!progress.beforeCompressedRead(compressedLength)) return;
                try (InputStream compressed = external
                        ? externalPayload(region.path().getParent(), chunkX, chunkZ)
                        : inlinePayload(channel, offset + 5L, payloadLength, sectorCount, fileSize)) {
                    if (compressed == null) {
                        progress.malformedChunks++;
                        continue;
                    }
                    InputStream decompressed = decompress(compressed, compression, progress);
                    if (decompressed == null) continue;
                    try (InputStream bounded = new BoundedInputStream(new BufferedInputStream(decompressed), progress,
                            MAX_DECOMPRESSED_CHUNK_BYTES)) {
                        Set<UUID> matches = NbtWolfUuidScanner.find(bounded, remaining);
                        for (UUID match : matches) {
                            EntityRegionRecoveryService.EntityLocation location =
                                    new EntityRegionRecoveryService.EntityLocation(
                                            source.worldId(), source.worldName(), chunkX, chunkZ);
                            if (found.putIfAbsent(match, location) == null) {
                                batch.put(match, location);
                                remaining.remove(match);
                            }
                        }
                    }
                } catch (IOException | RuntimeException failure) {
                    progress.malformedChunks++;
                }
            }
        } catch (IOException | SecurityException failure) {
            progress.malformedChunks++;
        } finally {
            if (!batch.isEmpty()) observer.accept(Map.copyOf(batch));
        }
    }

    private static InputStream inlinePayload(FileChannel channel, long offset, int length,
                                             int sectors, long fileSize) throws IOException {
        long allocated = (long) sectors * SECTOR_BYTES - 5L;
        if (length < 0 || length > MAX_COMPRESSED_CHUNK_BYTES || length > allocated || offset + length > fileSize) {
            return null;
        }
        ByteBuffer payload = ByteBuffer.allocate(length);
        if (!readFully(channel, payload, offset)) return null;
        return new ByteArrayInputStream(payload.array());
    }

    private static InputStream externalPayload(Path directory, int chunkX, int chunkZ) throws IOException {
        if (directory == null) return null;
        Path external = directory.resolve("c." + chunkX + "." + chunkZ + ".mcc").normalize();
        if (!external.getParent().equals(directory.normalize())
                || !Files.isRegularFile(external, LinkOption.NOFOLLOW_LINKS)) return null;
        long length = Files.size(external);
        if (length < 1 || length > MAX_COMPRESSED_CHUNK_BYTES) return null;
        return Files.newInputStream(external, StandardOpenOption.READ);
    }

    private static long externalLength(Path directory, int chunkX, int chunkZ) {
        if (directory == null) return -1L;
        Path external = directory.resolve("c." + chunkX + "." + chunkZ + ".mcc").normalize();
        try {
            if (!external.getParent().equals(directory.normalize())
                    || !Files.isRegularFile(external, LinkOption.NOFOLLOW_LINKS)) return -1L;
            long length = Files.size(external);
            return length > 0 && length <= MAX_COMPRESSED_CHUNK_BYTES ? length : -1L;
        } catch (IOException | SecurityException ignored) {
            return -1L;
        }
    }

    private static InputStream decompress(InputStream input, int compression, ScanProgress progress)
            throws IOException {
        return switch (compression) {
            case 1 -> new GZIPInputStream(input);
            case 2 -> new InflaterInputStream(input);
            case 3 -> input;
            default -> {
                progress.unsupportedCompressionChunks++;
                yield null;
            }
        };
    }

    private static boolean readFully(FileChannel channel, ByteBuffer target, long offset) throws IOException {
        while (target.hasRemaining()) {
            int read = channel.read(target, offset + target.position());
            if (read < 0) return false;
            if (read == 0) return false;
        }
        return true;
    }

    private static int safeChunkCoordinate(int region, int local) {
        long coordinate = (long) region * 32L + local;
        return coordinate < Integer.MIN_VALUE || coordinate > Integer.MAX_VALUE
                ? Integer.MIN_VALUE : (int) coordinate;
    }

    private record RegionPath(Path path, int x, int z) {
    }

    private static final class ScanProgress {
        private final EntityRecoverySettings settings;
        private final long started;
        private final BooleanSupplier cancelled;
        private long regionFilesExamined;
        private long chunksExamined;
        private long compressedBytes;
        private long decompressedBytes;
        private int malformedChunks;
        private int unsupportedCompressionChunks;

        private ScanProgress(EntityRecoverySettings settings, long started, BooleanSupplier cancelled) {
            this.settings = settings;
            this.started = started;
            this.cancelled = cancelled;
        }

        private boolean canContinue() {
            return !Thread.currentThread().isInterrupted() && !cancelled.getAsBoolean();
        }

        private void consumeDecompressed(long bytes) throws IOException {
            if (bytes < 0) throw new IOException("Negative decompressed byte count");
            decompressedBytes = saturatingAdd(decompressedBytes, bytes);
            if (!canContinue()) throw new IOException("Entity recovery cancelled");
        }

        private boolean beforeCompressedRead(long bytes) {
            if (bytes < 0 || !canContinue()) return false;
            long nextTotal = saturatingAdd(compressedBytes, bytes);
            long expectedNanos;
            try {
                expectedNanos = Math.multiplyExact(nextTotal, TimeUnit.SECONDS.toNanos(1L))
                        / settings.bytesPerSecond();
            } catch (ArithmeticException overflow) {
                expectedNanos = Long.MAX_VALUE;
            }
            while (canContinue()) {
                long elapsed = System.nanoTime() - started;
                long remaining = expectedNanos - elapsed;
                if (remaining <= 0L) {
                    compressedBytes = nextTotal;
                    return true;
                }
                try {
                    TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100L)));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return false;
        }

        private void pauseAfterRegion() {
            if (settings.pauseMillisBetweenRegions() <= 0 || !canContinue()) return;
            try {
                Thread.sleep(settings.pauseMillisBetweenRegions());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        private static long saturatingAdd(long current, long addition) {
            if (addition > Long.MAX_VALUE - current) return Long.MAX_VALUE;
            return current + addition;
        }
    }

    private static final class BoundedInputStream extends InputStream {
        private final InputStream delegate;
        private final ScanProgress progress;
        private final long perChunkLimit;
        private long chunkBytes;

        private BoundedInputStream(InputStream delegate, ScanProgress progress, long perChunkLimit) {
            this.delegate = delegate;
            this.progress = progress;
            this.perChunkLimit = perChunkLimit;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0) consumed(1L);
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            int read = delegate.read(bytes, offset, length);
            if (read > 0) consumed(read);
            return read;
        }

        private void consumed(long bytes) throws IOException {
            if (chunkBytes + bytes > perChunkLimit) throw new IOException("Entity chunk exceeds byte limit");
            chunkBytes += bytes;
            progress.consumeDecompressed(bytes);
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }

    private static final class NbtWolfUuidScanner {
        private final DataInputStream input;
        private final Map<UUID, UUID> targets;
        private final Set<UUID> found = new HashSet<>();
        private int nodes;

        private NbtWolfUuidScanner(InputStream input, Map<UUID, UUID> targets) {
            this.input = new DataInputStream(input);
            this.targets = targets;
        }

        private static Set<UUID> find(InputStream input, Map<UUID, UUID> targets) throws IOException {
            NbtWolfUuidScanner scanner = new NbtWolfUuidScanner(input, targets);
            int rootType = scanner.input.readUnsignedByte();
            if (rootType != 10) throw new IOException("Entity chunk root is not a compound");
            scanner.input.readUTF();
            scanner.scanRootCompound(0);
            return scanner.found;
        }

        private void scanRootCompound(int depth) throws IOException {
            requireDepth(depth);
            while (true) {
                int type = input.readUnsignedByte();
                if (type == 0) return;
                node();
                String name = input.readUTF();
                if (type == 9 && "Entities".equals(name)) scanEntities(depth + 1);
                else skipPayload(type, depth + 1);
            }
        }

        private void scanEntities(int depth) throws IOException {
            requireDepth(depth);
            int elementType = input.readUnsignedByte();
            int length = checkedLength(input.readInt(), MAX_LIST_ELEMENTS);
            if (elementType != 10) {
                for (int index = 0; index < length; index++) skipPayload(elementType, depth + 1);
                return;
            }
            for (int index = 0; index < length; index++) scanEntity(depth + 1);
        }

        private void scanEntity(int depth) throws IOException {
            requireDepth(depth);
            UUID uuid = null;
            Long most = null;
            Long least = null;
            UUID owner = null;
            Long ownerMost = null;
            Long ownerLeast = null;
            String entityType = null;
            while (true) {
                int type = input.readUnsignedByte();
                if (type == 0) break;
                node();
                String name = input.readUTF();
                if (type == 11 && "UUID".equals(name)) {
                    int length = checkedLength(input.readInt(), MAX_ARRAY_BYTES / Integer.BYTES);
                    if (length == 4) {
                        int first = input.readInt();
                        int second = input.readInt();
                        int third = input.readInt();
                        int fourth = input.readInt();
                        uuid = new UUID(((long) first << 32) | Integer.toUnsignedLong(second),
                                ((long) third << 32) | Integer.toUnsignedLong(fourth));
                    } else {
                        skipBytes(Math.multiplyExact((long) length, Integer.BYTES));
                    }
                } else if (type == 4 && "UUIDMost".equals(name)) {
                    most = input.readLong();
                } else if (type == 4 && "UUIDLeast".equals(name)) {
                    least = input.readLong();
                } else if (type == 11 && "Owner".equals(name)) {
                    owner = readUuidIntArray();
                } else if (type == 8 && ("OwnerUUID".equals(name) || "Owner".equals(name))) {
                    owner = parseUuid(input.readUTF());
                } else if (type == 4 && "OwnerUUIDMost".equals(name)) {
                    ownerMost = input.readLong();
                } else if (type == 4 && "OwnerUUIDLeast".equals(name)) {
                    ownerLeast = input.readLong();
                } else if (type == 8 && "id".equals(name)) {
                    entityType = input.readUTF();
                } else {
                    skipPayload(type, depth + 1);
                }
            }
            if (uuid == null && most != null && least != null) uuid = new UUID(most, least);
            if (owner == null && ownerMost != null && ownerLeast != null) owner = new UUID(ownerMost, ownerLeast);
            if (uuid != null && owner != null && owner.equals(targets.get(uuid))
                    && ("minecraft:wolf".equals(entityType) || "wolf".equals(entityType))) found.add(uuid);
        }

        private UUID readUuidIntArray() throws IOException {
            int length = checkedLength(input.readInt(), MAX_ARRAY_BYTES / Integer.BYTES);
            if (length != 4) {
                skipBytes(Math.multiplyExact((long) length, Integer.BYTES));
                return null;
            }
            int first = input.readInt();
            int second = input.readInt();
            int third = input.readInt();
            int fourth = input.readInt();
            return new UUID(((long) first << 32) | Integer.toUnsignedLong(second),
                    ((long) third << 32) | Integer.toUnsignedLong(fourth));
        }

        private static UUID parseUuid(String value) {
            try {
                return value == null || value.isBlank() ? null : UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }

        private void skipPayload(int type, int depth) throws IOException {
            requireDepth(depth);
            switch (type) {
                case 0 -> { }
                case 1 -> skipBytes(1L);
                case 2 -> skipBytes(2L);
                case 3, 5 -> skipBytes(4L);
                case 4, 6 -> skipBytes(8L);
                case 7 -> skipBytes(checkedArrayBytes(input.readInt(), 1));
                case 8 -> input.readUTF();
                case 9 -> {
                    int elementType = input.readUnsignedByte();
                    int length = checkedLength(input.readInt(), MAX_LIST_ELEMENTS);
                    for (int index = 0; index < length; index++) {
                        node();
                        skipPayload(elementType, depth + 1);
                    }
                }
                case 10 -> {
                    while (true) {
                        int childType = input.readUnsignedByte();
                        if (childType == 0) break;
                        node();
                        input.readUTF();
                        skipPayload(childType, depth + 1);
                    }
                }
                case 11 -> skipBytes(checkedArrayBytes(input.readInt(), Integer.BYTES));
                case 12 -> skipBytes(checkedArrayBytes(input.readInt(), Long.BYTES));
                default -> throw new IOException("Unknown NBT tag type: " + type);
            }
        }

        private long checkedArrayBytes(int length, int elementBytes) throws IOException {
            int checked = checkedLength(length, MAX_ARRAY_BYTES / elementBytes);
            return Math.multiplyExact((long) checked, elementBytes);
        }

        private int checkedLength(int length, int maximum) throws IOException {
            if (length < 0 || length > maximum) throw new IOException("Invalid NBT collection length: " + length);
            return length;
        }

        private void skipBytes(long bytes) throws IOException {
            if (bytes < 0 || bytes > MAX_ARRAY_BYTES) throw new IOException("Invalid NBT byte length: " + bytes);
            long remaining = bytes;
            while (remaining > 0) {
                long skipped = input.skip(remaining);
                if (skipped <= 0) {
                    if (input.read() < 0) throw new EOFException("Unexpected end of NBT data");
                    skipped = 1;
                }
                remaining -= skipped;
            }
        }

        private void requireDepth(int depth) throws IOException {
            if (depth > MAX_NBT_DEPTH) throw new IOException("NBT depth limit exceeded");
        }

        private void node() throws IOException {
            if (++nodes > MAX_NBT_NODES) throw new IOException("NBT node limit exceeded");
        }
    }
}
