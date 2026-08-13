package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.utils.RegistryUtils;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Performs bounded, server-authoritative dog healing transactions. */
public final class DogHealingService {
    private static final double HEALTH_EPSILON = 1.0E-7D;
    private static final int MAX_TARGETS_PER_COMMAND = 512;
    private static final int MAX_ITEMS_PER_COMMAND = 512;

    private final MyDog plugin;

    public DogHealingService(MyDog plugin) {
        this.plugin = plugin;
    }

    public Result heal(Player player, List<Dog> requestedDogs) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Köpek iyileştirme işlemi ana sunucu thread'inde çalışmalıdır");
        }
        List<Material> configuredMaterials = plugin.getHealingMaterials();
        if (findNextItem(player, configuredMaterials) == null) return Result.withInvalidMaterial();

        int healedDogs = 0;
        int consumedItems = 0;
        int unloadedDogs = 0;
        int alreadyFullDogs = 0;
        int blockedDogs = 0;
        double restoredHealth = 0.0D;
        int examinedDogs = 0;
        boolean inventoryChanged = false;
        boolean materialsExhausted = false;
        boolean operationLimitReached = false;

        List<Dog> targets = requestedDogs == null ? List.of() : requestedDogs;
        for (Dog dog : targets) {
            if (examinedDogs++ >= MAX_TARGETS_PER_COMMAND || consumedItems >= MAX_ITEMS_PER_COMMAND) {
                operationLimitReached = true;
                break;
            }
            if (findNextItem(player, configuredMaterials) == null) {
                materialsExhausted = true;
                break;
            }
            if (!player.getUniqueId().equals(dog.getOwnerId())) {
                plugin.getDiagnostics().warningRateLimited("heal-owner-" + dog.getDogId(), 60_000L,
                        "HEAL_OWNERSHIP_MISMATCH",
                        "İyileştirme hedefi komutu kullanan oyuncuya ait değildi ve atlandı.",
                        Map.of("playerUuid", player.getUniqueId(), "wolfUuid", dog.getDogId(),
                                "recordedOwnerUuid", String.valueOf(dog.getOwnerId())));
                continue;
            }

            Wolf wolf = dog.getWolf();
            if (wolf == null || !wolf.isValid() || wolf.isDead()) {
                unloadedDogs++;
                continue;
            }
            AttributeInstance maximumHealth = wolf.getAttribute(RegistryUtils.maxHealth());
            if (maximumHealth == null || !validHealth(wolf.getHealth(), maximumHealth.getValue())) {
                blockedDogs++;
                plugin.getDiagnostics().errorRateLimited("heal-health-" + wolf.getUniqueId(), 60_000L,
                        "HEAL_INVALID_HEALTH_STATE",
                        "Köpek iyileştirilirken geçerli sağlık niteliği bulunamadı.",
                        healthContext(player, wolf, maximumHealth), null);
                continue;
            }
            if (wolf.getHealth() + HEALTH_EPSILON >= maximumHealth.getValue()) {
                alreadyFullDogs++;
                continue;
            }

            boolean healedThisDog = false;
            while (wolf.isValid() && !wolf.isDead()) {
                if (consumedItems >= MAX_ITEMS_PER_COMMAND) {
                    operationLimitReached = true;
                    break;
                }
                SelectedItem selected = findNextItem(player, configuredMaterials);
                if (selected == null) {
                    materialsExhausted = true;
                    break;
                }
                double currentHealth = wolf.getHealth();
                double maxHealth = maximumHealth.getValue();
                double requestedHeal = allowedHeal(currentHealth, maxHealth,
                        HealingMaterialSettings.VANILLA_HEAL_POINTS,
                        HealingMaterialSettings.VANILLA_HEAL_POINTS);
                if (requestedHeal <= 0.0D) break;

                EntityRegainHealthEvent event = new EntityRegainHealthEvent(
                        wolf, requestedHeal, EntityRegainHealthEvent.RegainReason.EATING);
                plugin.getServer().getPluginManager().callEvent(event);
                if (event.isCancelled()) {
                    blockedDogs++;
                    plugin.getDiagnostics().infoRateLimited("heal-cancelled-" + wolf.getUniqueId(), 60_000L,
                            "HEAL_EVENT_CANCELLED",
                            "Bir eklenti köpeğin eşya ile iyileştirilmesini iptal etti.",
                            itemContext(player, wolf, maximumHealth, selected));
                    break;
                }

                currentHealth = wolf.getHealth();
                maxHealth = maximumHealth.getValue();
                double acceptedHeal = allowedHeal(currentHealth, maxHealth, event.getAmount(),
                        HealingMaterialSettings.VANILLA_HEAL_POINTS);
                ItemStack currentSlot = player.getInventory().getItem(selected.slot());
                if (acceptedHeal <= 0.0D || !matchesSnapshot(currentSlot, selected.before())) {
                    if (acceptedHeal > 0.0D) {
                        inventoryChanged = true;
                        plugin.getDiagnostics().warning("HEAL_INVENTORY_CHANGED",
                                "İyileştirme olayı sırasında seçilen envanter slotu değişti; işlem durduruldu.",
                                itemContext(player, wolf, maximumHealth, selected));
                    } else {
                        blockedDogs++;
                    }
                    break;
                }

                ItemStack consumedState = consumedState(selected.before());
                try {
                    player.getInventory().setItem(selected.slot(), cloneOrNull(consumedState));
                    if (!matchesState(player.getInventory().getItem(selected.slot()), consumedState)) {
                        throw new IllegalStateException("Envanter tüketim yazımı doğrulanamadı");
                    }
                } catch (RuntimeException exception) {
                    restoreSlot(player, selected, consumedState, exception);
                    plugin.getDiagnostics().error("HEAL_ITEM_CONSUME_FAILED",
                            "İyileştirme malzemesi güvenli biçimde tüketilemedi; sağlık değiştirilmedi.",
                            itemContext(player, wolf, maximumHealth, selected), exception);
                    blockedDogs++;
                    break;
                }

                try {
                    wolf.setHealth(Math.min(maxHealth, currentHealth + acceptedHeal));
                } catch (RuntimeException exception) {
                    double gainedAfterFailure = safeHealthGain(wolf, currentHealth);
                    if (gainedAfterFailure > HEALTH_EPSILON) {
                        consumedItems++;
                        restoredHealth += gainedAfterFailure;
                        healedThisDog = true;
                        plugin.getDiagnostics().error("HEAL_APPLY_PARTIAL_FAILURE",
                                "Sağlık değişti ancak API hata verdi; ücretsiz iyileştirmeyi önlemek için tüketim korundu.",
                                itemContext(player, wolf, maximumHealth, selected), exception);
                    } else {
                        restoreSlot(player, selected, consumedState, exception);
                        plugin.getDiagnostics().error("HEAL_APPLY_FAILED",
                                "Malzeme tüketimi geri alındı; köpeğin sağlığı değiştirilemedi.",
                                itemContext(player, wolf, maximumHealth, selected), exception);
                        blockedDogs++;
                    }
                    break;
                }

                double gained = safeHealthGain(wolf, currentHealth);
                if (gained <= HEALTH_EPSILON) {
                    restoreSlot(player, selected, consumedState, null);
                    blockedDogs++;
                    plugin.getDiagnostics().warning("HEAL_NO_HEALTH_GAIN",
                            "Sağlık artmadığı için malzeme tüketimi geri alındı.",
                            itemContext(player, wolf, maximumHealth, selected));
                    break;
                }
                consumedItems++;
                restoredHealth += gained;
                healedThisDog = true;
            }
            if (healedThisDog) healedDogs++;
            if (inventoryChanged || operationLimitReached || materialsExhausted) break;
        }

        return new Result(false, healedDogs, consumedItems, restoredHealth, unloadedDogs,
                alreadyFullDogs, blockedDogs, materialsExhausted, operationLimitReached, inventoryChanged);
    }

    /** Handles a direct right-click feed without allowing Vanilla to bypass the configured material list. */
    public InteractionResult healFromHand(Player player, Dog dog, Wolf wolf, EquipmentSlot hand) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Besleme ana sunucu thread'inde çalışmalıdır");
        ItemStack held = handItem(player, hand);
        ItemStack before = held == null ? null : held.clone();
        Material type = before == null ? Material.AIR : before.getType();
        if (!HealingMaterialSettings.isAllowed(type)) return InteractionResult.NOT_WOLF_FOOD;
        if (dog == null || wolf == null || !player.getUniqueId().equals(dog.getOwnerId())
                || !plugin.getHealingMaterials().contains(type) || !isPlainHealingItem(before, type)) {
            return InteractionResult.REJECTED;
        }
        AttributeInstance maximum = wolf.getAttribute(RegistryUtils.maxHealth());
        if (maximum == null || !validHealth(wolf.getHealth(), maximum.getValue())) return InteractionResult.REJECTED;
        if (wolf.getHealth() + HEALTH_EPSILON >= maximum.getValue()) return InteractionResult.FULL;

        double originalHealth = wolf.getHealth();
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(wolf,
                allowedHeal(originalHealth, maximum.getValue(), HealingMaterialSettings.VANILLA_HEAL_POINTS,
                        HealingMaterialSettings.VANILLA_HEAL_POINTS),
                EntityRegainHealthEvent.RegainReason.EATING);
        plugin.getServer().getPluginManager().callEvent(event);
        double accepted = allowedHeal(wolf.getHealth(), maximum.getValue(), event.getAmount(),
                HealingMaterialSettings.VANILLA_HEAL_POINTS);
        ItemStack current = handItem(player, hand);
        if (event.isCancelled() || accepted <= 0.0D || !matchesSnapshot(current, before)) {
            return InteractionResult.REJECTED;
        }

        double beforeApply = wolf.getHealth();
        ItemStack consumed = player.getGameMode() == GameMode.CREATIVE ? before.clone() : consumedState(before);
        if (player.getGameMode() != GameMode.CREATIVE) {
            try {
                setHandItem(player, hand, cloneOrNull(consumed));
                if (!matchesState(handItem(player, hand), consumed)) throw new IllegalStateException("El yazımı doğrulanamadı");
            } catch (RuntimeException exception) {
                restoreHand(player, hand, before, consumed, exception);
                plugin.getDiagnostics().error("FEED_ITEM_CONSUME_FAILED",
                        "Doğrudan besleme malzemesi tüketilemedi; sağlık değiştirilmedi.",
                        Map.of("playerUuid", player.getUniqueId(), "wolfUuid", wolf.getUniqueId(),
                                "hand", hand.name(), "material", type.getKey()), exception);
                return InteractionResult.REJECTED;
            }
        }
        try {
            wolf.setHealth(Math.min(maximum.getValue(), beforeApply + accepted));
        } catch (RuntimeException exception) {
            if (safeHealthGain(wolf, beforeApply) <= HEALTH_EPSILON && player.getGameMode() != GameMode.CREATIVE) {
                restoreHand(player, hand, before, consumed, exception);
            }
            plugin.getDiagnostics().error("FEED_HEALTH_APPLY_FAILED",
                    "Doğrudan beslemede sağlık API işlemi başarısız oldu.",
                    Map.of("playerUuid", player.getUniqueId(), "wolfUuid", wolf.getUniqueId(),
                            "hand", hand.name(), "material", type.getKey()), exception);
            return InteractionResult.REJECTED;
        }
        if (safeHealthGain(wolf, beforeApply) <= HEALTH_EPSILON) {
            if (player.getGameMode() != GameMode.CREATIVE) restoreHand(player, hand, before, consumed, null);
            return InteractionResult.REJECTED;
        }
        return InteractionResult.HEALED;
    }

    static boolean isPlainHealingItem(ItemStack item, Material material) {
        return item != null && material != null && item.getType() == material
                && HealingMaterialSettings.isAllowed(material)
                && item.getAmount() > 0 && item.getAmount() <= item.getMaxStackSize()
                && !item.hasItemMeta();
    }

    static double allowedHeal(double currentHealth, double maxHealth, double proposedHeal, double itemHealLimit) {
        if (!validHealth(currentHealth, maxHealth) || !Double.isFinite(proposedHeal)
                || !Double.isFinite(itemHealLimit) || proposedHeal <= 0.0D || itemHealLimit <= 0.0D
                || currentHealth + HEALTH_EPSILON >= maxHealth) return 0.0D;
        return Math.min(Math.min(itemHealLimit, proposedHeal), maxHealth - currentHealth);
    }

    private static boolean validHealth(double currentHealth, double maxHealth) {
        return Double.isFinite(currentHealth) && Double.isFinite(maxHealth)
                && currentHealth >= 0.0D && maxHealth > 0.0D && currentHealth <= maxHealth + HEALTH_EPSILON;
    }

    private static SelectedItem findNextItem(Player player, List<Material> materials) {
        PlayerInventory inventory = player.getInventory();
        int storageSize = inventory.getStorageContents().length;
        for (Material material : materials) {
            if (!HealingMaterialSettings.isAllowed(material)) continue;
            for (int slot = 0; slot < storageSize; slot++) {
                ItemStack item = inventory.getItem(slot);
                if (isPlainHealingItem(item, material)) return new SelectedItem(slot, item.clone());
            }
        }
        return null;
    }

    private static ItemStack consumedState(ItemStack before) {
        if (before.getAmount() == 1) return null;
        ItemStack remainder = before.clone();
        remainder.setAmount(before.getAmount() - 1);
        return remainder;
    }

    private static boolean matchesSnapshot(ItemStack current, ItemStack snapshot) {
        return matchesState(current, snapshot);
    }

    private static boolean matchesState(ItemStack current, ItemStack expected) {
        if (expected == null) return current == null || current.getType().isAir();
        return current != null && current.getAmount() == expected.getAmount() && current.isSimilar(expected);
    }

    private static ItemStack cloneOrNull(ItemStack item) {
        return item == null ? null : item.clone();
    }

    private static ItemStack handItem(Player player, EquipmentSlot hand) {
        return hand == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
    }

    private static void setHandItem(Player player, EquipmentSlot hand, ItemStack item) {
        if (hand == EquipmentSlot.OFF_HAND) player.getInventory().setItemInOffHand(item);
        else player.getInventory().setItemInMainHand(item);
    }

    private void restoreHand(Player player, EquipmentSlot hand, ItemStack before, ItemStack consumed,
                             Throwable originalFailure) {
        try {
            ItemStack current = handItem(player, hand);
            if (matchesSnapshot(current, before)) return;
            if (!matchesState(current, consumed)) {
                plugin.getDiagnostics().error("FEED_ITEM_ROLLBACK_CONFLICT",
                        "Besleme rollback işleminde el değişti; dupe önlemek için üzerine yazılmadı.",
                        Map.of("playerUuid", player.getUniqueId(), "hand", hand.name(),
                                "material", before.getType().getKey()), originalFailure);
                return;
            }
            setHandItem(player, hand, before.clone());
        } catch (RuntimeException rollbackFailure) {
            if (originalFailure != null) originalFailure.addSuppressed(rollbackFailure);
            plugin.getDiagnostics().error("FEED_ITEM_ROLLBACK_FAILED",
                    "Besleme malzemesi başarısız işlemden sonra geri yüklenemedi.",
                    Map.of("playerUuid", player.getUniqueId(), "hand", hand.name(),
                            "material", before.getType().getKey()), rollbackFailure);
        }
    }

    private void restoreSlot(Player player, SelectedItem selected, ItemStack consumedState, Throwable originalFailure) {
        try {
            ItemStack current = player.getInventory().getItem(selected.slot());
            if (matchesSnapshot(current, selected.before())) return;
            if (!matchesState(current, consumedState)) {
                plugin.getDiagnostics().error("HEAL_ITEM_ROLLBACK_CONFLICT",
                        "Rollback sırasında envanter slotu başka bir işlemce değiştirildi; dupe önlemek için üzerine yazılmadı.",
                        Map.of("playerUuid", player.getUniqueId(), "slot", selected.slot(),
                                "material", selected.before().getType().getKey()), originalFailure);
                return;
            }
            player.getInventory().setItem(selected.slot(), selected.before().clone());
        } catch (RuntimeException rollbackFailure) {
            if (originalFailure != null) originalFailure.addSuppressed(rollbackFailure);
            plugin.getDiagnostics().error("HEAL_ITEM_ROLLBACK_FAILED",
                    "Başarısız iyileştirmeden sonra envanter slotu geri yüklenemedi; envanter incelenmeli.",
                    Map.of("playerUuid", player.getUniqueId(), "slot", selected.slot(),
                            "material", selected.before().getType().getKey()), rollbackFailure);
        }
    }

    private static double safeHealthGain(Wolf wolf, double before) {
        double gained = wolf.getHealth() - before;
        return Double.isFinite(gained) && gained > 0.0D ? gained : 0.0D;
    }

    private static Map<String, Object> healthContext(Player player, Wolf wolf, AttributeInstance maximum) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("playerUuid", player.getUniqueId());
        context.put("wolfUuid", wolf.getUniqueId());
        context.put("wolfValid", wolf.isValid());
        context.put("wolfDead", wolf.isDead());
        context.put("health", wolf.getHealth());
        context.put("maxHealth", maximum == null ? "missing" : maximum.getValue());
        context.put("world", wolf.getWorld().getKey());
        return context;
    }

    private static Map<String, Object> itemContext(Player player, Wolf wolf, AttributeInstance maximum,
                                                   SelectedItem selected) {
        Map<String, Object> context = healthContext(player, wolf, maximum);
        context.put("slot", selected.slot());
        context.put("material", selected.before().getType().getKey());
        context.put("stackAmount", selected.before().getAmount());
        return context;
    }

    private record SelectedItem(int slot, ItemStack before) {
    }

    public enum InteractionResult {
        NOT_WOLF_FOOD,
        FULL,
        HEALED,
        REJECTED
    }

    public record Result(boolean invalidMaterial, int healedDogs, int consumedItems, double restoredHealth,
                         int unloadedDogs, int alreadyFullDogs, int blockedDogs, boolean materialsExhausted,
                         boolean operationLimitReached, boolean inventoryChanged) {
        private static Result withInvalidMaterial() {
            return new Result(true, 0, 0, 0.0D, 0, 0, 0,
                    false, false, false);
        }
    }
}
