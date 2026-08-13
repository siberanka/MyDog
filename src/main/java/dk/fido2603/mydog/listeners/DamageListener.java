package dk.fido2603.mydog.listeners;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dk.fido2603.mydog.MyDog;

import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.objects.LevelFactory;
import dk.fido2603.mydog.utils.RegistryUtils;
import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

public class DamageListener implements Listener {
    private final MyDog plugin;
	private final Map<UUID, Long> lowHealthCooldowns = new HashMap<>();


	public DamageListener(MyDog p) {
        this.plugin = p;
    }

	/**
	 * EntityDamageEvent Handling for when Dog receives Damage to another Entity.
	 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onWolfReceivesEntityDamage(EntityDamageByEntityEvent e) {
        if (e.getEntity().getType() != EntityType.WOLF || !(MyDog.getDogManager().isDog(e.getEntity().getUniqueId()))) {
            return;
        }
        EntityType type = e.getDamager().getType();
        if (type == EntityType.PLAYER) {
            Dog wolf = MyDog.getDogManager().getDog(e.getEntity().getUniqueId());
            if (wolf != null && wolf.getOwnerId().equals(e.getDamager().getUniqueId())) {
                e.setCancelled(true);
            }
        }
        if (type == EntityType.ARROW && !plugin.allowArrowDamage) {
            e.setCancelled(true);
        }

        // TODO something with a Dog's equipped armor to lower damage caused
    }

	/**
	 * EntityDamageEvent Handling for when Dog does Damage to another Entity.
	 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWolfDoesEntityDamage(EntityDamageByEntityEvent e) {
        if (e.getDamager().getType() != EntityType.WOLF || !(MyDog.getDogManager().isDog(e.getDamager().getUniqueId())) || plugin.lifesteal == 0.0D) {
            return;
        }

        if (e.getFinalDamage() > 0) {
            double healthPoints = e.getFinalDamage() * plugin.lifesteal;

            if (healthPoints > 0) {
                plugin.logDebug("Lifesteal event, dog stole " + healthPoints + " health!");

                Wolf wolf = (Wolf) e.getDamager();
                Dog dog = MyDog.getDogManager().getDog(wolf.getUniqueId());
                if (dog == null) return;

                int dogsLevel = dog.getLevel();
                if (dogsLevel < 1) {
                    plugin.logDebug("Level was under 1, setting level to 1");
                    dogsLevel = 1;
                }

                LevelFactory.Level level = plugin.dogLevels.get(dogsLevel);
                if (level == null) {
                    plugin.logDebug("Level object is null, returning!");
                    return;
                }

                double health = level.health;
                if (health < 10.0) {
                    health = 10.0;
                }

                AttributeInstance wolfMaxHealth = wolf.getAttribute(RegistryUtils.maxHealth());

                if (wolfMaxHealth != null && wolfMaxHealth.getValue() != health) {
                    wolfMaxHealth.setBaseValue(health);
                }

                if (wolf.getHealth() < health) {
                    // If health would overflow, just set full health
                    wolf.setHealth(Math.min(wolf.getHealth() + healthPoints, health));
                    plugin.logDebug("Gave the dog, " + dog.getDogName() + ", " + healthPoints + " in health.");
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent) {
            EntityDamageByEntityEvent damageEvent = (EntityDamageByEntityEvent) event;
            if (damageEvent.getDamager() instanceof Wolf && damageEvent.getEntity() instanceof LivingEntity) {
                if (!(MyDog.getDogManager().isDog(damageEvent.getDamager().getUniqueId())) || (damageEvent.getFinalDamage() < ((LivingEntity) damageEvent.getEntity()).getHealth())) {
                    return;
                }

                plugin.logDebug("Dog has killed " + event.getEntityType() + " with a final blow dealing " + event.getFinalDamage() + " HP!");
                if (plugin.useLevels) {
                    int gainedExp = experienceFor(event.getEntityType());

                    // Give the Dog the experience
                    Dog dog = MyDog.getDogManager().getDog(damageEvent.getDamager().getUniqueId());
                    if (dog == null) return;
                    plugin.logDebug("Giving " + dog.getDogName() + " " + gainedExp + " experience!");
                    try {
                        dog.giveExperience(gainedExp);
                    } catch (RuntimeException | LinkageError exception) {
                        plugin.getDiagnostics().errorRateLimited("kill-exp-" + dog.getDogId(), 60_000L,
                                "KILL_EXPERIENCE_FAILED",
                                "Öldürme deneyimi işlenemedi; hata hasar event zincirinden izole edildi.",
                                Map.of("wolfUuid", dog.getDogId(), "ownerUuid", dog.getOwnerId(),
                                        "victimUuid", damageEvent.getEntity().getUniqueId(),
                                        "victimType", damageEvent.getEntityType(), "experience", gainedExp),
                                exception);
                    }
                }
            }
        }
    }

    private int experienceFor(EntityType type) {
        String key = type.getKey().getKey();
        return switch (key) {
            case "bat", "axolotl", "bee", "ocelot", "cat", "parrot", "cod", "chicken", "fox",
                    "silverfish", "pufferfish", "rabbit", "salmon", "shulker", "slime", "snow_golem",
                    "spider", "zombie", "skeleton", "squid", "glow_squid", "tropical_fish", "turtle",
                    "frog", "allay" -> 5;
            case "cow", "mooshroom", "pig", "sheep", "wolf", "wandering_trader", "villager", "stray" -> 8;
            case "cave_spider", "panda", "creeper", "drowned", "dolphin", "wither_skeleton", "strider",
                    "donkey", "goat", "camel", "witch", "skeleton_horse", "vex", "vindicator", "horse",
                    "trader_llama", "husk", "llama", "mule", "zombie_horse", "zombie_villager", "sniffer",
                    "piglin", "zombified_piglin", "polar_bear" -> 20;
            case "endermite", "guardian", "magma_cube", "piglin_brute", "zoglin", "phantom", "pillager",
                    "enderman" -> 40;
            case "blaze", "evoker", "ghast", "hoglin", "illusioner" -> 60;
            case "iron_golem", "ravager" -> 70;
            case "player" -> plugin.allowPlayerKillExp ? 70 : 0;
            case "elder_guardian", "giant" -> 90;
            case "wither", "warden", "ender_dragon" -> 200;
            default -> 0;
        };
    }

	/**
	 * Handles the EntityDamageEvent for checking damage dealt to a Dog entity by every damage source.
	 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityDamage(EntityDamageEvent e) {
		boolean isReceiverWolf = e.getEntity().getType() == EntityType.WOLF;
		boolean isWolfDog = MyDog.getDogManager().isDog(e.getEntity().getUniqueId());

		if (!isReceiverWolf || !isWolfDog) {
			return;
		}

		Wolf wolf = (Wolf) e.getEntity();
		Dog dog = MyDog.getDogManager().getDog(wolf.getUniqueId());
		if (dog == null) {
			return;
		}

		if (plugin.isLowHealthMessageEnabled) {
			// Low Health Check
			int dogsLevel = dog.getLevel();
			if (dogsLevel < 1) {
				dogsLevel = 1;
			}

			LevelFactory.Level level = plugin.dogLevels.get(dogsLevel);
			if (level == null) {
				return;  // Should not happen (normally)
			}

			double maxHealth = level.health;
			if (maxHealth < 5.0) {
				maxHealth = 5.0;
			}

			// calculate health after damage calculation
			double healthAfterDamage = wolf.getHealth() - e.getFinalDamage();
			boolean isLifeUnderPercent = healthAfterDamage <= (maxHealth * plugin.lowHealthThreshold);

			if (isLifeUnderPercent && healthAfterDamage > 0) {
				UUID dogId = dog.getDogId();
				long lastMessage = lowHealthCooldowns.getOrDefault(dogId, 0L);

				long now = System.currentTimeMillis();
				long cooldownMillis = plugin.lowHealthMessageCooldown; // cooldown to not spam the player

				if (now - lastMessage >= cooldownMillis) {
					Player player = Bukkit.getPlayer(dog.getOwnerId());
					if (player != null && player.isOnline()) {
						MyDog.getLanguageManager().send(player, "pet.low-health",
								"dogName", Component.text(dog.getDogName(), dog.getDogColor()),
								"health", Math.round(healthAfterDamage));
					}
					lowHealthCooldowns.put(dogId, now);
				}
			}
		}
	}
}
