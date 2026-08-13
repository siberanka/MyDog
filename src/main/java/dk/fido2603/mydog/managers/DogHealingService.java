package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.utils.RegistryUtils;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.inventory.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Performs bounded, server-authoritative dog healing transactions. */
public final class DogHealingService {
    public static final double STEAK_HEAL_POINTS = 2.0D;
    private static final double HEALTH_EPSILON = 1.0E-7D;
    private static final int MAX_TARGETS_PER_COMMAND = 512;

    private final MyDog plugin;

    public DogHealingService(MyDog plugin) {
        this.plugin = plugin;
    }

    public Result heal(Player player, List<Dog> requestedDogs) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Köpek iyileştirme işlemi ana sunucu thread'inde çalışmalıdır");
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!isPlainSteak(held)) return Result.withInvalidSteak();

        int healedDogs = 0;
        int consumedSteaks = 0;
        int unloadedDogs = 0;
        int alreadyFullDogs = 0;
        int blockedDogs = 0;
        double restoredHealth = 0.0D;
        int examinedDogs = 0;
        boolean inventoryChanged = false;
        boolean steaksExhausted = false;
        boolean targetLimitReached = false;

        for (Dog dog : requestedDogs) {
            if (examinedDogs++ >= MAX_TARGETS_PER_COMMAND) {
                targetLimitReached = true;
                break;
            }
            if (plainSteakAmount(player) == 0) {
                steaksExhausted = true;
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
            while (plainSteakAmount(player) > 0 && wolf.isValid() && !wolf.isDead()) {
                double currentHealth = wolf.getHealth();
                double maxHealth = maximumHealth.getValue();
                double requestedHeal = allowedHeal(currentHealth, maxHealth, STEAK_HEAL_POINTS);
                if (requestedHeal <= 0.0D) break;

                EntityRegainHealthEvent event = new EntityRegainHealthEvent(
                        wolf, requestedHeal, EntityRegainHealthEvent.RegainReason.EATING);
                plugin.getServer().getPluginManager().callEvent(event);
                if (event.isCancelled()) {
                    blockedDogs++;
                    plugin.getDiagnostics().infoRateLimited("heal-cancelled-" + wolf.getUniqueId(), 60_000L,
                            "HEAL_EVENT_CANCELLED",
                            "Bir eklenti köpeğin biftekle iyileştirilmesini iptal etti.",
                            healthContext(player, wolf, maximumHealth));
                    break;
                }

                // Event dinleyicileri sağlık veya envanter durumunu değiştirmiş olabilir.
                currentHealth = wolf.getHealth();
                maxHealth = maximumHealth.getValue();
                double acceptedHeal = allowedHeal(currentHealth, maxHealth, event.getAmount());
                if (acceptedHeal <= 0.0D) {
                    blockedDogs++;
                    break;
                }
                ItemStack beforeConsumption = player.getInventory().getItemInMainHand();
                if (!isPlainSteak(beforeConsumption)) {
                    inventoryChanged = true;
                    plugin.getDiagnostics().warning("HEAL_INVENTORY_CHANGED",
                            "İyileştirme olayı sırasında ana el değişti; işlem güvenli biçimde durduruldu.",
                            Map.of("playerUuid", player.getUniqueId(), "wolfUuid", wolf.getUniqueId(),
                                    "currentItem", beforeConsumption == null
                                            ? "null" : beforeConsumption.getType().getKey()));
                    break;
                }

                ItemStack rollback = beforeConsumption.clone();
                try {
                    consumeOne(player, beforeConsumption);
                } catch (RuntimeException exception) {
                    restoreMainHand(player, rollback, exception);
                    plugin.getDiagnostics().error("HEAL_STEAK_CONSUME_FAILED",
                            "Biftek güvenli biçimde tüketilemedi; sağlık değiştirilmedi.",
                            healthContext(player, wolf, maximumHealth), exception);
                    blockedDogs++;
                    break;
                }
                try {
                    wolf.setHealth(Math.min(maxHealth, currentHealth + acceptedHeal));
                } catch (RuntimeException exception) {
                    double gainedAfterFailure = wolf.getHealth() - currentHealth;
                    if (Double.isFinite(gainedAfterFailure) && gainedAfterFailure > HEALTH_EPSILON) {
                        consumedSteaks++;
                        restoredHealth += gainedAfterFailure;
                        healedThisDog = true;
                        plugin.getDiagnostics().error("HEAL_APPLY_PARTIAL_FAILURE",
                                "Sağlık değişti ancak API hata verdi; ücretsiz iyileştirme oluşturmamak için biftek tüketimi korundu.",
                                healthContext(player, wolf, maximumHealth), exception);
                    } else {
                        restoreMainHand(player, rollback, exception);
                        plugin.getDiagnostics().error("HEAL_APPLY_FAILED",
                                "Biftek tüketimi geri alındı; köpeğin sağlığı değiştirilemedi.",
                                healthContext(player, wolf, maximumHealth), exception);
                        blockedDogs++;
                    }
                    break;
                }

                double gained = wolf.getHealth() - currentHealth;
                if (!Double.isFinite(gained) || gained <= HEALTH_EPSILON) {
                    restoreMainHand(player, rollback, null);
                    blockedDogs++;
                    plugin.getDiagnostics().warning("HEAL_NO_HEALTH_GAIN",
                            "Sağlık artmadığı için biftek tüketimi geri alındı.",
                            healthContext(player, wolf, maximumHealth));
                    break;
                }
                consumedSteaks++;
                restoredHealth += gained;
                healedThisDog = true;
            }
            if (healedThisDog) healedDogs++;
            if (inventoryChanged) break;
            if (plainSteakAmount(player) == 0
                    && wolf.isValid() && !wolf.isDead()
                    && wolf.getHealth() + HEALTH_EPSILON < maximumHealth.getValue()) {
                steaksExhausted = true;
                break;
            }
        }

        return new Result(false, healedDogs, consumedSteaks, restoredHealth, unloadedDogs,
                alreadyFullDogs, blockedDogs, steaksExhausted, targetLimitReached, inventoryChanged);
    }

    static boolean isPlainSteak(ItemStack item) {
        return item != null && item.getType() == Material.COOKED_BEEF
                && item.getAmount() > 0 && item.getAmount() <= item.getMaxStackSize()
                && !item.hasItemMeta();
    }

    static double allowedHeal(double currentHealth, double maxHealth, double proposedHeal) {
        if (!validHealth(currentHealth, maxHealth) || !Double.isFinite(proposedHeal)
                || proposedHeal <= 0.0D || currentHealth + HEALTH_EPSILON >= maxHealth) return 0.0D;
        return Math.min(Math.min(STEAK_HEAL_POINTS, proposedHeal), maxHealth - currentHealth);
    }

    private static boolean validHealth(double currentHealth, double maxHealth) {
        return Double.isFinite(currentHealth) && Double.isFinite(maxHealth)
                && currentHealth >= 0.0D && maxHealth > 0.0D && currentHealth <= maxHealth + HEALTH_EPSILON;
    }

    private static int plainSteakAmount(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        return isPlainSteak(item) ? item.getAmount() : 0;
    }

    private static void consumeOne(Player player, ItemStack current) {
        if (current.getAmount() == 1) {
            player.getInventory().setItemInMainHand(null);
            return;
        }
        ItemStack remainder = current.clone();
        remainder.setAmount(current.getAmount() - 1);
        player.getInventory().setItemInMainHand(remainder);
    }

    private void restoreMainHand(Player player, ItemStack rollback, Throwable originalFailure) {
        try {
            player.getInventory().setItemInMainHand(rollback);
        } catch (RuntimeException rollbackFailure) {
            if (originalFailure != null) originalFailure.addSuppressed(rollbackFailure);
            plugin.getDiagnostics().error("HEAL_STEAK_ROLLBACK_FAILED",
                    "Başarısız iyileştirmeden sonra ana el geri yüklenemedi; envanter elle incelenmeli.",
                    Map.of("playerUuid", player.getUniqueId(), "rollbackAmount", rollback.getAmount()),
                    rollbackFailure);
        }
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

    public record Result(boolean invalidSteak, int healedDogs, int consumedSteaks, double restoredHealth,
                         int unloadedDogs, int alreadyFullDogs, int blockedDogs, boolean steaksExhausted,
                         boolean targetLimitReached, boolean inventoryChanged) {
        private static Result withInvalidSteak() {
            return new Result(true, 0, 0, 0.0D, 0, 0, 0,
                    false, false, false);
        }
    }
}
