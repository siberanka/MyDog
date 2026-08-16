package dk.fido2603.mydog.managers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

import dk.fido2603.mydog.MyDog;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.DyeColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

import dk.fido2603.mydog.objects.Dog;

public class DogManager {
    private final MyDog plugin;
    private FileConfiguration dogsConfig = null;
    private File dogsConfigFile = null;
    private final Random random = new Random();
    private long lastSaveTime = 0L;
    private BukkitTask deferredSave;
    private int mutationBatchDepth;
    private boolean batchedSaveRequested;

    private static final long TRADE_TTL_MILLIS = 30_000L;
    private static final double MAX_TRADE_PRICE = 1_000_000_000_000D;
    private final Map<UUID, TradeOffer> dogTrades = new HashMap<>();

    public DogManager(MyDog plugin) {
        this.plugin = plugin;
    }

    public void load() {
        if (this.dogsConfigFile == null) {
            this.dogsConfigFile = new File(this.plugin.getDataFolder(), "dogs.yml");
        }
        this.dogsConfig = YamlConfiguration.loadConfiguration(this.dogsConfigFile);
        int removed = purgeDeadRecords(this.dogsConfig);
        if (removed > 0) {
            save();
            this.plugin.log(removed + " eski ölü köpek kaydı temizlendi.");
        }
        this.plugin.log(this.dogsConfig.getKeys(false).size() + " köpek yüklendi.");
    }

    public void save() {
        if (deferredSave != null) {
            deferredSave.cancel();
            deferredSave = null;
        }
        this.lastSaveTime = System.currentTimeMillis();
        if ((this.dogsConfig == null) || (this.dogsConfigFile == null)) {
            return;
        }
        File parent = this.dogsConfigFile.getParentFile();
        File temporary = new File(parent, this.dogsConfigFile.getName() + ".tmp");
        try {
            Files.createDirectories(parent.toPath());
            Files.writeString(temporary.toPath(), this.dogsConfig.saveToString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary.toPath(), this.dogsConfigFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary.toPath(), this.dogsConfigFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            this.plugin.getLogger().severe("Köpek verileri kaydedilemedi: " + ex.getMessage());
            this.plugin.getDiagnostics().error("DOG_STORAGE_SAVE_FAILED",
                    "dogs.yml atomik olarak kaydedilemedi.",
                    Map.of("target", this.dogsConfigFile.getAbsolutePath(),
                            "temporary", temporary.getAbsolutePath()), ex);
            try {
                Files.deleteIfExists(temporary.toPath());
            } catch (IOException cleanupError) {
                this.plugin.logDebug("Geçici veri dosyası temizlenemedi: " + cleanupError.getMessage());
                this.plugin.getDiagnostics().error("DOG_STORAGE_TEMP_CLEANUP_FAILED",
                        "Başarısız kayıt sonrasında geçici dogs.yml dosyası temizlenemedi.",
                        Map.of("temporary", temporary.getAbsolutePath()), cleanupError);
            }
        }
    }

    public void saveTimed() {
        if (mutationBatchDepth > 0) {
            batchedSaveRequested = true;
            return;
        }
        if (plugin.instantSave) {
            save();
            return;
        }

        long elapsed = System.currentTimeMillis() - this.lastSaveTime;
        if (elapsed < 180000L) {
            if (deferredSave == null && plugin.isEnabled()) {
                long delayTicks = Math.max(1L, (180000L - elapsed + 49L) / 50L);
                deferredSave = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    deferredSave = null;
                    save();
                }, delayTicks);
            }
            return;
        }

        save();
    }

    /** Coalesces repeated save requests from one bounded, synchronous command mutation. */
    public void runMutationBatch(Runnable mutation) {
        Objects.requireNonNull(mutation, "mutation");
        mutationBatchDepth++;
        try {
            mutation.run();
        } finally {
            mutationBatchDepth--;
            if (mutationBatchDepth == 0 && batchedSaveRequested) {
                batchedSaveRequested = false;
                saveTimed();
            }
        }
    }

    /** Captures authoritative loaded positions before shutdown so LastSeen never lags behind a clean restart. */
    public void saveLoadedDogLocations() {
        if (dogsConfig == null) return;
        runMutationBatch(() -> {
            for (var world : plugin.getServer().getWorlds()) {
                for (Wolf wolf : world.getEntitiesByClass(Wolf.class)) {
                    Dog dog = getDog(wolf.getUniqueId());
                    if (dog != null) dog.saveDogLocation(wolf.getLocation());
                }
            }
        });
    }

    public FileConfiguration getDogsConfig() {
        return dogsConfig;
    }

    public boolean isDog(UUID dogId) {
        return dogId != null && dogsConfig != null && dogsConfig.isConfigurationSection(dogId.toString());
    }

    public void removeDog(UUID dogId) {
        removeDog(dogId, true);
    }

    public boolean removeDog(UUID dogId, boolean saveImmediately) {
        if (dogId != null && dogsConfig.contains(dogId.toString())) {
            var entity = plugin.getServer().getEntity(dogId);
            if (entity instanceof Wolf wolf) MyDog.getCompatibilityManager().cleanup(wolf);
            else MyDog.getCompatibilityManager().forgetManaged(dogId);
            dogsConfig.set(dogId.toString(), null);
            dogTrades.entrySet().removeIf(entry -> dogId.equals(entry.getValue().dogId()));
            if (saveImmediately) save();
            return true;
        }
        return false;
    }

    public void dogDied(UUID dogId) {
        removeDog(dogId);
    }

    static int purgeDeadRecords(FileConfiguration configuration) {
        int removed = 0;
        for (String key : new HashSet<>(configuration.getKeys(false))) {
            if (configuration.getBoolean(key + ".Dead", false)
                    || configuration.getBoolean(key + ".isDead", false)) {
                configuration.set(key, null);
                removed++;
            }
        }
        return removed;
    }

    public int dogsOwned(Player player) {
        return dogsOwned(player.getUniqueId());
    }

    public int dogsOwned(UUID playerId) {
        int dogs = 0;
        for (String dogUUID : dogsConfig.getKeys(false)) {
            plugin.logDebug(dogUUID);
            String ownerIdString = dogsConfig.getString(dogUUID + ".Owner");
            if (ownerIdString != null) {
                try {
                    if (UUID.fromString(ownerIdString).equals(playerId)) dogs++;
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("Geçersiz sahip UUID'sine sahip köpek kaydı atlandı: " + dogUUID);
                }
            }
        }
        return dogs;
    }

//    public void changeDogUUID(UUID oldDogID, UUID newDogID) {
//        Dog oldDog = getDog(oldDogID);
//        Dog newDog = null;
//        if (oldDog != null) {
//
//        }
//    }

    public synchronized boolean canTameMoreDogs(Player player) {
        if (player == null) return false;
        int limit = plugin.getDogLimitSettings().limitFor(player);
        return limit < 0 || dogsOwned(player.getUniqueId()) < limit;
    }

    public synchronized Dog newDog(Wolf dog, Player dogOwner) {
        if (!Bukkit.isPrimaryThread() || dog == null || dogOwner == null) return null;
        Dog existing = getDog(dog.getUniqueId());
        if (existing != null) return existing;
        if (!canTameMoreDogs(dogOwner)) {
            logLimitRejection(dog, dogOwner);
            return null;
        }
        int dogID = generateNewId(dogOwner.getUniqueId());
        return new Dog(dog, dogOwner, dogID, 1);
    }

    public synchronized Dog newDog(Wolf dog, Player dogOwner, String customName, DyeColor collarColor) {
        if (!Bukkit.isPrimaryThread() || dog == null || dogOwner == null) return null;
        Dog existing = getDog(dog.getUniqueId());
        if (existing != null) return existing;
        if (!canTameMoreDogs(dogOwner)) {
            logLimitRejection(dog, dogOwner);
            return null;
        }
        int dogID = generateNewId(dogOwner.getUniqueId());
        return new Dog(dog, dogOwner, customName, collarColor, dogID, null);
    }

    private void logLimitRejection(Wolf dog, Player owner) {
        plugin.getDiagnostics().infoRateLimited("dog-limit-" + owner.getUniqueId(), 60_000L,
                "DOG_LIMIT_REGISTRATION_REJECTED",
                "Merkezî limit kontrolü yeni köpek kaydını reddetti.",
                Map.of("playerUuid", owner.getUniqueId(), "wolfUuid", dog.getUniqueId(),
                        "ownedDogs", dogsOwned(owner.getUniqueId()),
                        "resolvedLimit", plugin.getDogLimitSettings().limitFor(owner)));
    }

    public UUID getDogOwnerId(UUID dogId) {
        if (!dogsConfig.contains(dogId.toString())) {
            return null;
        }
        String ownerIdString = dogsConfig.getString(dogId + ".Owner");
        if (ownerIdString == null) {
            return null;
        }
        try {
            return UUID.fromString(ownerIdString);
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("Geçersiz sahip UUID'sine sahip köpek kaydı atlandı: " + dogId);
            return null;
        }
    }

    public Dog getDog(UUID dogId) {
        UUID ownerId = getDogOwnerId(dogId);
        if (isDog(dogId) && ownerId != null) {
            return new Dog(dogId, ownerId);
        }
        return null;
    }

    public Dog getDog(int dogIdentifier, UUID ownerId) {
        for (String dogIdString : dogsConfig.getKeys(false)) {
            try {
                UUID dogId = UUID.fromString(dogIdString);
                if (readInteger(dogIdString + ".ID", -1) == dogIdentifier
                        && ownerId.equals(getDogOwnerId(dogId))) {
                    return new Dog(dogId, ownerId);
                }
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Geçersiz köpek UUID kaydı atlandı: " + dogIdString);
            }
        }

        return null;
    }

    public List<Dog> getDogs() {
        List<Dog> dogs = new ArrayList<>();

        for (String dogIdString : dogsConfig.getKeys(false)) {
            try {
                UUID dogId = UUID.fromString(dogIdString);
                Dog dog = getDog(dogId);
                if (dog != null) dogs.add(dog);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Geçersiz köpek UUID kaydı atlandı: " + dogIdString);
            }
        }

        return dogs;
    }

    /** Main-thread snapshot used by the read-only recovery worker; no Bukkit object crosses threads. */
    public Map<UUID, UUID> registeredDogOwnersSnapshot() {
        if (!Bukkit.isPrimaryThread() || dogsConfig == null) return Map.of();
        Map<UUID, UUID> owners = new LinkedHashMap<>();
        for (String key : dogsConfig.getKeys(false)) {
            try {
                UUID dogId = UUID.fromString(key);
                UUID ownerId = getDogOwnerId(dogId);
                if (ownerId != null) owners.put(dogId, ownerId);
            } catch (IllegalArgumentException ignored) {
                // Invalid records are already diagnosed by normal dogs.yml access paths.
            }
        }
        return Map.copyOf(owners);
    }

    /**
     * Refreshes chunk-accurate LastSeen data discovered from entity-region files.
     * Precise coordinates replace these chunk centres once the verified entity is loaded.
     */
    public int refreshRecoveredLocations(Map<UUID, EntityRegionRecoveryService.EntityLocation> recovered) {
        if (!Bukkit.isPrimaryThread() || dogsConfig == null || recovered == null || recovered.isEmpty()) return 0;
        int[] changed = {0};
        runMutationBatch(() -> {
            for (Map.Entry<UUID, EntityRegionRecoveryService.EntityLocation> entry : recovered.entrySet()) {
                UUID dogId = entry.getKey();
                EntityRegionRecoveryService.EntityLocation location = entry.getValue();
                if (!isDog(dogId) || location == null) continue;
                World world = plugin.getServer().getWorld(location.worldId());
                if (world == null || plugin.getTeleportPolicy().blocksWorld(world.getName())) continue;
                String base = dogId + ".LastSeen.";
                dogsConfig.set(base + "World", world.getName());
                dogsConfig.set(base + "WorldUUID", world.getUID().toString());
                dogsConfig.set(base + "X", ((long) location.chunkX() << 4) + 8.0D);
                if (!dogsConfig.contains(base + "Y")) dogsConfig.set(base + "Y", (double) world.getMinHeight());
                dogsConfig.set(base + "Z", ((long) location.chunkZ() << 4) + 8.0D);
                changed[0]++;
            }
            if (changed[0] > 0) saveTimed();
        });
        return changed[0];
    }

    public List<Dog> getDogs(UUID ownerId) {
        List<Dog> dogs = new ArrayList<>();

        for (String dogIdString : dogsConfig.getKeys(false)) {
            try {
                UUID dogId = UUID.fromString(dogIdString);
                if (ownerId.equals(getDogOwnerId(dogId))) dogs.add(new Dog(dogId, ownerId));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Geçersiz köpek UUID kaydı atlandı: " + dogIdString);
            }
        }

        return dogs;
    }

    public List<Dog> getAliveDogs(UUID ownerId) {
        return getDogs(ownerId);
    }

    public boolean handleNewTrade(Dog dog, Player receiver, double price) {
        purgeExpiredTrades();
        if (dog == null || receiver == null || !Double.isFinite(price) || price < 0.0D || price > MAX_TRADE_PRICE) {
            return false;
        }
        if (dogTrades.containsKey(receiver.getUniqueId())) {
            return false;
        }

        if (!canTameMoreDogs(receiver)) {
            return false;
        }

        dogTrades.put(receiver.getUniqueId(), new TradeOffer(
                dog.getDogId(), dog.getOwnerId(), price, System.currentTimeMillis() + TRADE_TTL_MILLIS));

        return true;
    }

    public boolean hasTrade(UUID recipient) {
        purgeExpiredTrades();
        return dogTrades.containsKey(recipient);
    }

    public Dog getTradeDog(UUID recipient) {
        TradeOffer trade = getActiveTrade(recipient);
        return trade == null ? null : getDog(trade.dogId());
    }

    public Double getTradePrice(UUID recipient) {
        TradeOffer trade = getActiveTrade(recipient);
        return trade == null ? null : trade.price();
    }

    public UUID getTradeSeller(UUID recipient) {
        TradeOffer trade = getActiveTrade(recipient);
        return trade == null ? null : trade.sellerId();
    }

    public boolean acceptTrade(Player accepter) {
        TradeOffer offer = getActiveTrade(accepter.getUniqueId());
        if (offer == null || !canTameMoreDogs(accepter)) {
            return false;
        }
        Dog dog = getDog(offer.dogId());
        Player seller = plugin.getServer().getPlayer(offer.sellerId());
        if (dog == null || seller == null || !seller.isOnline()
                || !offer.sellerId().equals(dog.getOwnerId())) {
            dogTrades.remove(accepter.getUniqueId());
            return false;
        }

        boolean charged = false;
        if (offer.price() > 0.0D) {
            if (MyDog.getEconomy() == null || !MyDog.getEconomy().has(accepter, offer.price())) return false;
            EconomyResponse withdrawal = MyDog.getEconomy().withdrawPlayer(accepter, offer.price());
            if (!withdrawal.transactionSuccess()) return false;
            charged = true;
        }

        if (!dog.setOwner(accepter)) {
            if (charged) MyDog.getEconomy().depositPlayer(accepter, offer.price());
            return false;
        }

        if (charged) {
            EconomyResponse payment = MyDog.getEconomy().depositPlayer(seller, offer.price());
            if (!payment.transactionSuccess()) {
                boolean ownershipRolledBack = dog.setOwner(seller);
                EconomyResponse refund = MyDog.getEconomy().depositPlayer(accepter, offer.price());
                save();
                plugin.getLogger().severe("Takas ödemesi başarısız oldu; sahiplik geri alma=" + ownershipRolledBack
                        + ", alıcı iadesi=" + refund.transactionSuccess());
                plugin.getDiagnostics().warning("TRADE_PAYMENT_ROLLBACK",
                        "Ekonomi ödemesi başarısız oldu; sahiplik geri alma ve iade uygulandı.",
                        Map.of("dogUuid", dog.getDogId(), "sellerUuid", seller.getUniqueId(),
                                "buyerUuid", accepter.getUniqueId(), "price", offer.price(),
                                "ownershipRolledBack", ownershipRolledBack,
                                "refundSucceeded", refund.transactionSuccess()));
                return false;
            }
        }
        dogTrades.remove(accepter.getUniqueId());
        save();
        return true;
    }

    public boolean denyTrade(Player denier) {
        if (!hasTrade(denier.getUniqueId())) {
            return false;
        }

        dogTrades.remove(denier.getUniqueId());
        return true;
    }

    private TradeOffer getActiveTrade(UUID recipient) {
        purgeExpiredTrades();
        return dogTrades.get(recipient);
    }

    private void purgeExpiredTrades() {
        long now = System.currentTimeMillis();
        dogTrades.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
    }

    private record TradeOffer(UUID dogId, UUID sellerId, double price, long expiresAt) {
    }

    public String newDogName() {
        int dogNameNumber = random.nextInt(plugin.dogNames.size());
        return plugin.dogNames.get(dogNameNumber);
    }

    public boolean setNewId(Dog dog, int id) {
        if (dog == null || id < 1) {
            return false;
        }
        // If another dog is already using the ID
        if (!dog.setIdentifier(id)) {
            Dog dog2 = getDog(id, dog.getOwnerId());
            if (dog2 != null && dog2.setIdentifier(generateNewId(dog.getOwnerId()))) {
                return dog.setIdentifier(id);
            }
        } else {
            return true;
        }
        return false;
    }

    public int generateNewId(UUID dogOwnerId) {
        int id = 1;
        List<Dog> dogs = MyDog.getDogManager().getDogs(dogOwnerId);

        if (!dogs.isEmpty()) {
            plugin.logDebug("Running new generator for ID");

            while (true) {
                plugin.logDebug("Running loop - Dogs size: " + dogs.size());
                boolean isUsed = false;
                for (Dog dog : dogs) {
                    plugin.logDebug("Current dog: " + dog.getDogName() + " - " + dog.getIdentifier() + " ID to search: " + id);
                    if (dog.getIdentifier() == id) {
                        plugin.logDebug("ID already used - ID: " + id);
                        isUsed = true;
                        break;
                    }
                }
                if (!isUsed) {
                    plugin.logDebug("Found a free ID: " + id);
                    break;
                }
                id++;
            }
            plugin.logDebug("ok");
        } else {
            plugin.logDebug("Dogs list is empty!");
        }

        plugin.logDebug("Returning ID: " + id);
        return id;
    }

    private int readInteger(String path, int fallback) {
        Object value = dogsConfig.get(path);
        if (value instanceof Number number) return number.intValue();
        if (value instanceof String string) {
            try {
                return Integer.parseInt(string);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public void handleNewLevel(Dog dog) {
        plugin.logDebug("Dog levelup! Level before: " + (dog.getLevel() - 1) + " - Level now: " + dog.getLevel());
        UUID ownerId = dog.getOwnerId();
        Player owner = plugin.getServer().getPlayer(ownerId);
        if (owner != null && owner.isOnline()) {
            try {
                MyDog.getLanguageManager().send(owner, "pet.level-up",
                        "dogName", Component.text(dog.getDogName(), dog.getDogColor()),
                        "level", dog.getLevel());
            } catch (RuntimeException | LinkageError exception) {
                plugin.getDiagnostics().errorRateLimited("level-message-" + ownerId, 60_000L,
                        "LEVEL_UP_MESSAGE_FAILED",
                        "Seviye atlama mesajı gönderilemedi; seviye işlemi tamamlanmaya devam etti.",
                        Map.of("wolfUuid", dog.getDogId(), "ownerUuid", ownerId, "level", dog.getLevel()),
                        exception);
            }

            try {
                MyDog.getParticleUtils().newLevelUpParticle(plugin.getServer().getEntity(dog.getDogId()));
            } catch (RuntimeException | LinkageError exception) {
                plugin.getDiagnostics().errorRateLimited("level-particle-" + dog.getDogId(), 60_000L,
                        "LEVEL_UP_PARTICLE_FAILED",
                        "Seviye atlama partikülü gösterilemedi; seviye işlemi tamamlanmaya devam etti.",
                        Map.of("wolfUuid", dog.getDogId(), "ownerUuid", ownerId, "level", dog.getLevel()),
                        exception);
            }
            try {
                owner.playSound(owner.getLocation(), plugin.levelUpSound, 3.0F, 1.0F);
            } catch (RuntimeException | LinkageError exception) {
                plugin.getDiagnostics().errorRateLimited("level-sound-" + ownerId, 60_000L,
                        "LEVEL_UP_SOUND_PLAYBACK_FAILED",
                        "Seviye atlama sesi çalınamadı; seviye işlemi tamamlanmaya devam etti.",
                        Map.of("wolfUuid", dog.getDogId(), "ownerUuid", ownerId,
                                "level", dog.getLevel(), "sound", plugin.levelUpSound), exception);
            }
        }
        try {
            dog.updateWolf();
        } catch (RuntimeException | LinkageError exception) {
            plugin.getDiagnostics().error("LEVEL_UP_WOLF_UPDATE_FAILED",
                    "Seviye sonrası kurt özellikleri güncellenemedi; XP ve seviye kaydı korundu.",
                    Map.of("wolfUuid", dog.getDogId(), "ownerUuid", ownerId, "level", dog.getLevel()), exception);
        }
    }
}
