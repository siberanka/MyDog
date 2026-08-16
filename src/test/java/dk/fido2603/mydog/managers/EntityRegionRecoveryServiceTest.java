package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class EntityRegionRecoveryServiceTest {
    private static final EntityRecoverySettings UNTHROTTLED =
            new EntityRecoverySettings(1024L * 1024L * 1024L, 0);

    @TempDir
    Path temporaryDirectory;

    @Test
    void findsRegisteredTamedWolfAndNeverWritesTheRegion() throws Exception {
        UUID wolfId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        Path region = writeRegion(entities, -2, 3, 4, 7, wolfChunk(wolfId, ownerId), 2);
        byte[] before = Files.readAllBytes(region);

        var result = scan(Map.of(wolfId, ownerId), entities,
                Set.of(new EntityRegionRecoveryService.RegionCoordinate(-2, 3)), allBorder());

        var location = result.locations().get(wolfId);
        assertEquals(-60, location.chunkX());
        assertEquals(103, location.chunkZ());
        assertEquals(1, result.chunksExamined());
        assertFalse(result.cancelled());
        assertArrayEquals(before, Files.readAllBytes(region));
    }

    @Test
    void rejectsWolfWhoseStoredOwnerDoesNotMatchDogsFile() throws Exception {
        UUID wolfId = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0, wolfChunk(wolfId, UUID.randomUUID()), 2);

        var result = scan(Map.of(wolfId, UUID.randomUUID()), entities, Set.of(), allBorder());

        assertTrue(result.locations().isEmpty());
    }

    @Test
    void ignoresMatchingUuidStoredOnlyInsideNestedEntityData() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0,
                wolfChunkWithNestedUuid(UUID.randomUUID(), owner, target), 2);

        var result = scan(Map.of(target, owner), entities, Set.of(), allBorder());

        assertTrue(result.locations().isEmpty());
    }

    @Test
    void rejectsCorruptCollectionLengths() throws Exception {
        UUID target = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0, oversizedEntityList(), 2);

        var result = scan(Map.of(target, UUID.randomUUID()), entities, Set.of(), allBorder());

        assertTrue(result.locations().isEmpty());
        assertEquals(1, result.malformedChunks());
    }

    @Test
    void scansPreferredRegionFirstAndPublishesProgressImmediately() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, -9, -9, 0, 0, wolfChunk(UUID.randomUUID(), owner), 2);
        writeRegion(entities, 4, 5, 1, 2, wolfChunk(target, owner), 2);
        AtomicInteger publications = new AtomicInteger();
        UUID worldId = UUID.randomUUID();

        var result = EntityRegionScanner.scan(Map.of(target, owner), List.of(
                        new EntityRegionRecoveryService.WorldSource(worldId, "world", entities,
                                Set.of(new EntityRegionRecoveryService.RegionCoordinate(4, 5)))),
                UNTHROTTLED, () -> false, found -> publications.incrementAndGet());

        assertTrue(result.locations().containsKey(target));
        assertEquals(1, result.regionFilesExamined());
        assertEquals(1, publications.get());
    }

    @Test
    void onlySearchesExistingRegionsIntersectingWorldBorder() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0, wolfChunk(UUID.randomUUID(), owner), 2);
        writeRegion(entities, 10, 10, 0, 0, wolfChunk(target, owner), 2);

        var result = scan(Map.of(target, owner), entities, Set.of(), new int[]{-1, 1, -1, 1});

        assertTrue(result.locations().isEmpty());
        assertEquals(1, result.regionFilesExamined());
    }

    @Test
    void exhaustiveSearchDoesNotStopAtFormerRegionLimit() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        for (int region = 0; region < 520; region++) {
            writeRegion(entities, region, 0, 0, 0, wolfChunk(UUID.randomUUID(), owner), 3);
        }

        var result = scan(Map.of(target, owner), entities, Set.of(), allBorder());

        assertEquals(520, result.regionFilesExamined());
        assertEquals(520, result.chunksExamined());
        assertFalse(result.cancelled());
    }

    @Test
    void cooperativeCancellationStopsWithoutFailure() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        for (int region = 0; region < 10; region++) {
            writeRegion(entities, region, 0, 0, 0, wolfChunk(UUID.randomUUID(), owner), 3);
        }
        AtomicInteger checks = new AtomicInteger();
        UUID worldId = UUID.randomUUID();

        var result = EntityRegionScanner.scan(Map.of(target, owner), List.of(
                        new EntityRegionRecoveryService.WorldSource(worldId, "world", entities, Set.of())),
                UNTHROTTLED, () -> checks.incrementAndGet() > 8, ignored -> { });

        assertTrue(result.cancelled());
        assertTrue(result.regionFilesExamined() < 10);
        assertNull(result.failure());
    }

    @Test
    void unsupportedCompressionFailsClosed() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0, wolfChunk(target, owner), 4);

        var result = scan(Map.of(target, owner), entities, Set.of(), allBorder());

        assertTrue(result.locations().isEmpty());
        assertEquals(1, result.unsupportedCompressionChunks());
    }

    @Test
    void concurrentSubscribersShareOnePhysicalScan() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID worldId = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0, wolfChunk(target, owner), 3);
        EntityRegionRecoveryService service = new EntityRegionRecoveryService();
        CountDownLatch completions = new CountDownLatch(2);
        AtomicInteger subscriberFinds = new AtomicInteger();
        AtomicInteger globalFinds = new AtomicInteger();
        EntityRegionRecoveryService.Listener listener = new EntityRegionRecoveryService.Listener() {
            @Override
            public void onFound(Map<UUID, EntityRegionRecoveryService.EntityLocation> found) {
                subscriberFinds.incrementAndGet();
            }

            @Override
            public void onComplete(EntityRegionRecoveryService.Result result) {
                completions.countDown();
            }
        };
        var worlds = List.of(new EntityRegionRecoveryService.WorldSource(worldId, "world", entities, Set.of()));
        try {
            service.search(Map.of(target, owner), Set.of(target), worlds,
                    new EntityRecoverySettings(4_096L, 0), found -> globalFinds.incrementAndGet(), listener);
            service.search(Map.of(target, owner), Set.of(target), worlds,
                    new EntityRecoverySettings(4_096L, 0), found -> globalFinds.incrementAndGet(), listener);

            assertTrue(completions.await(5, TimeUnit.SECONDS));
            assertEquals(2, subscriberFinds.get());
            assertEquals(1, globalFinds.get());
        } finally {
            service.close();
        }
    }

    @Test
    void closingOneSubscriptionDoesNotStopTheSharedPhysicalScan() throws Exception {
        UUID target = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID worldId = UUID.randomUUID();
        Path entities = Files.createDirectory(temporaryDirectory.resolve("entities"));
        writeRegion(entities, 0, 0, 0, 0, wolfChunk(UUID.randomUUID(), owner), 3);
        writeRegion(entities, 1, 0, 0, 0, wolfChunk(UUID.randomUUID(), owner), 3);
        writeRegion(entities, 2, 0, 0, 0, wolfChunk(target, owner), 3);
        CountDownLatch globallyFound = new CountDownLatch(1);
        EntityRegionRecoveryService service = new EntityRegionRecoveryService();
        var worlds = List.of(new EntityRegionRecoveryService.WorldSource(worldId, "world", entities, Set.of()));
        try {
            EntityRegionRecoveryService.Subscription subscription = service.search(
                    Map.of(target, owner), Set.of(target), worlds,
                    new EntityRecoverySettings(1024L * 1024L * 1024L, 100),
                    found -> globallyFound.countDown(), EntityRegionRecoveryService.Listener.NOOP);

            subscription.close();

            assertTrue(globallyFound.await(5, TimeUnit.SECONDS),
                    "Dinleyici ayrılsa da paylaşılan tarama ve kalıcı konum callback'i sürmeli");
        } finally {
            service.close();
        }
    }

    private EntityRegionRecoveryService.Result scan(Map<UUID, UUID> dogs, Path entities,
                                                     Set<EntityRegionRecoveryService.RegionCoordinate> preferred,
                                                     int[] border) {
        UUID worldId = UUID.randomUUID();
        return EntityRegionScanner.scan(dogs, List.of(new EntityRegionRecoveryService.WorldSource(
                        worldId, "world", entities, preferred, border[0], border[1], border[2], border[3])),
                UNTHROTTLED, () -> false, ignored -> { });
    }

    private static int[] allBorder() {
        return new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE};
    }

    private static byte[] wolfChunk(UUID wolfId, UUID ownerId) throws IOException {
        return entityChunk(wolfId, ownerId, null);
    }

    private static byte[] wolfChunkWithNestedUuid(UUID wolfId, UUID ownerId, UUID nestedId) throws IOException {
        return entityChunk(wolfId, ownerId, nestedId);
    }

    private static byte[] entityChunk(UUID wolfId, UUID ownerId, UUID nestedId) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeByte(10);
            output.writeUTF("");
            output.writeByte(9);
            output.writeUTF("Entities");
            output.writeByte(10);
            output.writeInt(1);
            output.writeByte(8);
            output.writeUTF("id");
            output.writeUTF("minecraft:wolf");
            writeUuid(output, "UUID", wolfId);
            writeUuid(output, "Owner", ownerId);
            if (nestedId != null) {
                output.writeByte(10);
                output.writeUTF("Brain");
                writeUuid(output, "UUID", nestedId);
                output.writeByte(0);
            }
            output.writeByte(0);
            output.writeByte(0);
        }
        return bytes.toByteArray();
    }

    private static byte[] oversizedEntityList() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeByte(10);
            output.writeUTF("");
            output.writeByte(9);
            output.writeUTF("Entities");
            output.writeByte(10);
            output.writeInt(Integer.MAX_VALUE);
        }
        return bytes.toByteArray();
    }

    private static void writeUuid(DataOutputStream output, String name, UUID uuid) throws IOException {
        output.writeByte(11);
        output.writeUTF(name);
        output.writeInt(4);
        output.writeInt((int) (uuid.getMostSignificantBits() >>> 32));
        output.writeInt((int) uuid.getMostSignificantBits());
        output.writeInt((int) (uuid.getLeastSignificantBits() >>> 32));
        output.writeInt((int) uuid.getLeastSignificantBits());
    }

    private static Path writeRegion(Path directory, int regionX, int regionZ, int localX, int localZ,
                                    byte[] nbt, int compression) throws IOException {
        ByteArrayOutputStream compressedBytes = new ByteArrayOutputStream();
        if (compression == 2) {
            try (DeflaterOutputStream compressed = new DeflaterOutputStream(compressedBytes)) {
                compressed.write(nbt);
            }
        } else {
            compressedBytes.write(nbt);
        }
        byte[] compressed = compressedBytes.toByteArray();
        int storedLength = compressed.length + 1;
        int sectors = Math.max(1, (storedLength + 4 + 4095) / 4096);
        ByteBuffer region = ByteBuffer.allocate((2 + sectors) * 4096);
        int slot = localZ * 32 + localX;
        region.putInt(slot * 4, (2 << 8) | sectors);
        region.position(2 * 4096);
        region.putInt(storedLength);
        region.put((byte) compression);
        region.put(compressed);
        Path path = directory.resolve("r." + regionX + "." + regionZ + ".mca");
        Files.write(path, region.array());
        return path;
    }
}
