package dk.fido2603.mydog.listeners;

import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.objects.LevelFactory.Level;
import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.managers.DogHealingService;
import dk.fido2603.mydog.utils.RegistryUtils;
import dk.fido2603.mydog.utils.MessageUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.*;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

public class WolfMainListener implements Listener {
    private final MyDog plugin;
    private final DogHealingService healingService;

    public WolfMainListener(MyDog p) {
        this.plugin = p;
        this.healingService = new DogHealingService(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityTameEvent(EntityTameEvent event) {
        if (event.getEntity().getType() != EntityType.WOLF || !(event.getOwner() instanceof Player)) {
            return;
        }

        Wolf wolf = (Wolf) event.getEntity();
        if (!MyDog.getCompatibilityManager().canRegister(wolf)) return;

        Player owner = (Player) event.getOwner();

        if (!MyDog.getDogManager().canTameMoreDogs(owner)) {
            MyDog.getLanguageManager().send(owner, "pet.tame-limit");
            event.setCancelled(true);
            return;
        }

        // Make the task for getting the doggo, we want it to load in first...
        BukkitRunnable newTamedDog = new BukkitRunnable() {
            @Override
            public void run() {
                if (!wolf.isValid() || !wolf.isTamed() || wolf.getOwner() == null
                        || !owner.getUniqueId().equals(wolf.getOwner().getUniqueId())) return;
                if (MyDog.getDogManager().isDog(wolf.getUniqueId())
                        || !MyDog.getCompatibilityManager().canRegister(wolf)) return;
                plugin.logDebug("Running newTamedDog BukkitRunnable...");
                String originalName = MessageUtils.plain(wolf.customName());
                Dog dog = MyDog.getDogManager().newDog(wolf, owner,
                        originalName.isBlank() ? null : originalName, null);
                if (dog == null) {
                    wolf.setTamed(false);
                    MyDog.getLanguageManager().send(owner, "pet.tame-limit");
                    return;
                }
                plugin.logDebug("Yeni köpek: " + dog.getDogName() + " - UUID: " + dog.getDogId() + " - Sahip: " + owner.getName());
                Location dogLocation = dog.getDogLocation();
                if (dogLocation != null) plugin.logDebug("Köpek konumu: " + dogLocation);

                if (!dog.updateWolf()) {
                    plugin.logDebug("Köpek özellikleri uygulanamadı; kayıt geri alındı.");
                    MyDog.getDogManager().removeDog(wolf.getUniqueId());
                    return;
                }
                plugin.logDebug("Finished setting custom dog name! Tame successful!");

                MyDog.getLanguageManager().send(owner, "pet.new",
                        "dogName", Component.text(dog.getDogName(), dog.getDogColor()));
            }
        };

        // Run the DoggoMaker task
        newTamedDog.runTaskLater(plugin, 2);
    }

    @EventHandler
    public void onEntityDeathEvent(EntityDeathEvent event) {
        if (event.getEntity().getType() != EntityType.WOLF || !MyDog.getDogManager().isDog(event.getEntity().getUniqueId())) {
            return;
        }

        UUID dogId = event.getEntity().getUniqueId();
        Dog dog;
        String dogName;
        NamedTextColor dogColor;
        int dogLevel;
        Date dogBirthday;
        UUID ownerId;
        try {
            dog = MyDog.getDogManager().getDog(dogId);
            if (dog == null) return;
            dogName = dog.getDogName();
            dogColor = dog.getDogColor();
            dogLevel = dog.getLevel();
            dogBirthday = dog.getBirthday();
            ownerId = dog.getOwnerId();
        } finally {
            // Bildirim ya da bozuk eski veri hata verse bile ölü kayıt kalmamalıdır.
            MyDog.getDogManager().dogDied(dogId);
        }
        Player owner = plugin.getServer().getPlayer(ownerId);

        if (owner != null && owner.isOnline()) {
            Date today = new Date();
            long diff = Math.abs(today.getTime() - dogBirthday.getTime());
            Component levelText = plugin.useLevels
                    ? MyDog.getLanguageManager().message("pet.dead-level", "level", dogLevel)
                    : Component.empty();
            MyDog.getLanguageManager().send(owner, "pet.dead",
                    "dogName", Component.text(dogName, dogColor),
                    "time", MyDog.getLanguageManager().duration(diff),
                    "deadDogLevel", levelText);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onWolfPlayerInteract(PlayerInteractEntityEvent event) {
        Entity entity = event.getRightClicked();
        if (!(entity instanceof Wolf)) {
            return;
        }

        Dog dog = MyDog.getDogManager().getDog(entity.getUniqueId());

        if (dog == null) {
            plugin.logDebug("Dog is null!");
        }

        EquipmentSlot hand = event.getHand();
        Player player = event.getPlayer();
        Wolf wolf = (Wolf) entity;
        ItemStack item = null;

        if (hand.equals(EquipmentSlot.HAND) && player.getEquipment() != null) {
            item = player.getEquipment().getItemInMainHand();
        } else if (hand.equals(EquipmentSlot.OFF_HAND) && player.getEquipment() != null) {
            item = player.getEquipment().getItemInOffHand();
        } else {
            plugin.logDebug("No item in hand.");
        }

        saveDogLocation(dog, wolf);

        // 0 = OK
        // 1 = Failed
        // 2 = Cancel event
        if (onWolfPlayerInteractAlreadyTamed(dog, wolf, player) == 2) {
            plugin.logDebug("AlreadyTamed event: Cancelled");
            event.setCancelled(true);
            return;
        }

        if (onWolfPlayerInteractPet(dog, item, player) == 2) {
            plugin.logDebug("Petting event: Cancelled");
            event.setCancelled(true);
            return;
        }

        if (onWolfPlayerInteractChangeColor(dog, wolf, item, player) == 2) {
            plugin.logDebug("ChangeColor event: Cancelled");
            event.setCancelled(true);
            return;
        }

        if (onWolfPlayerInteractFeed(dog, wolf, item, player, hand) == 2) {
            plugin.logDebug("Feed event: Cancelled");
            event.setCancelled(true);
            return;
        }

        if (onWolfPlayerInteractRename(dog, item, player) == 2) {
            plugin.logDebug("Rename event: Cancelled");
            event.setCancelled(true);
        }
    }

    public void saveDogLocation(Dog dog, Wolf wolf) {
        if (dog != null && wolf != null) {
            plugin.logDebug("Saved dog location!");
            dog.saveDogLocation(wolf.getLocation());
        }
    }

    public int onWolfPlayerInteractAlreadyTamed(Dog dog, Wolf wolf, Player player) {
        if (dog != null || player == null) {
            return 0; // OK
        }

        // Make the wolf into a dog, if it's tamed
        if (wolf.isValid() && wolf.isTamed() && wolf.getOwner() != null) {
            if (!wolf.getOwner().getUniqueId().equals(player.getUniqueId())) {
                return 1; // Error
            }
            Player owner = player;

            if (!MyDog.getCompatibilityManager().canRegister(wolf)) return 1;

            if (!MyDog.getDogManager().canTameMoreDogs(owner)) {
                MyDog.getLanguageManager().send(owner, "pet.tame-limit");
                return 1; // Error
            }

            String customName = MessageUtils.plain(wolf.customName());
            DyeColor collarColor = wolf.getCollarColor();

            if ((customName == null || customName.isEmpty()) && collarColor == DyeColor.RED) {
                // No custom name or collar color
                dog = MyDog.getDogManager().newDog(wolf, owner, null, null);
            } else if (customName == null || customName.isEmpty()) {
                // No custom name
                dog = MyDog.getDogManager().newDog(wolf, owner, null, collarColor);
            } else if (collarColor == DyeColor.RED) {
                // No collar color
                dog = MyDog.getDogManager().newDog(wolf, owner, customName, null);
            } else {
                // Custom name and collar color
                dog = MyDog.getDogManager().newDog(wolf, owner, customName, collarColor);
            }
            if (dog == null) {
                MyDog.getLanguageManager().send(owner, "pet.tame-limit");
                return 1;
            }
            plugin.logDebug("Önceden evcil köpek kaydedildi: " + dog.getDogName() + " - UUID: " + dog.getDogId() + " - Sahip: " + owner.getName());
            Location dogLocation = dog.getDogLocation();
            if (dogLocation != null) plugin.logDebug("Köpek konumu: " + dogLocation);

            if (!dog.updateWolf()) {
                MyDog.getDogManager().removeDog(wolf.getUniqueId());
                return 1; // Error
            }

            MyDog.getLanguageManager().send(owner, "pet.new",
                    "dogName", Component.text(dog.getDogName(), dog.getDogColor()));
        }
        return 0; // OK
    }

    public int onWolfPlayerInteractFeed(Dog dog, Wolf wolf, ItemStack item, Player player, EquipmentSlot hand) {
        if (dog == null || item == null) {
            return 0; // OK
        }

        if (plugin.getHealingMaterials().contains(item.getType())) {
            int dogsLevel = dog.getLevel();
            if (dogsLevel < 1) {
                plugin.logDebug("Level was under 1, setting level to 1");
                dogsLevel = 1;
            }

            Level level = plugin.dogLevels.get(dogsLevel);
            if (level == null) {
                plugin.logDebug("Level object is null, returning!");
                return 1; // Error
            }

            double health = level.health;
            if (health < 10.0) {
                health = 10.0;
            }

            AttributeInstance wolfMaxHealth = wolf.getAttribute(RegistryUtils.maxHealth());

            if (wolfMaxHealth != null && wolfMaxHealth.getValue() != health) {
                wolfMaxHealth.setBaseValue(health);
            }
        }
        DogHealingService.InteractionResult result = healingService.healFromHand(player, dog, wolf, hand);
        if (result == DogHealingService.InteractionResult.NOT_WOLF_FOOD) {
            if (player.isSneaking()) {
                dog.pet(player);
                return 2;
            }
            return 0;
        }
        return result == DogHealingService.InteractionResult.FULL ? 0 : 2;
    }

    public int onWolfPlayerInteractChangeColor(Dog dog, Wolf wolf, ItemStack item, Player player) {
        if (dog == null || wolf == null || item == null || player == null) {
            return 0; // OK
        }

        if (!dog.getOwnerId().equals(player.getUniqueId())) {
            return 1; // Error
        }

        DyeColor dc = null;
        switch (item.getType()) {
            case BLACK_DYE:
                dc = DyeColor.BLACK;
                break;
            case BLUE_DYE:
                dc = DyeColor.BLUE;
                break;
            case BROWN_DYE:
                dc = DyeColor.BROWN;
                break;
            case CYAN_DYE:
                dc = DyeColor.CYAN;
                break;
            case GRAY_DYE:
                dc = DyeColor.GRAY;
                break;
            case GREEN_DYE:
                dc = DyeColor.GREEN;
                break;
            case LIGHT_BLUE_DYE:
                dc = DyeColor.LIGHT_BLUE;
                break;
            case LIGHT_GRAY_DYE:
                dc = DyeColor.LIGHT_GRAY;
                break;
            case LIME_DYE:
                dc = DyeColor.LIME;
                break;
            case MAGENTA_DYE:
                dc = DyeColor.MAGENTA;
                break;
            case ORANGE_DYE:
                dc = DyeColor.ORANGE;
                break;
            case PINK_DYE:
                dc = DyeColor.PINK;
                break;
            case PURPLE_DYE:
                dc = DyeColor.PURPLE;
                break;
            case RED_DYE:
                dc = DyeColor.RED;
                break;
            case YELLOW_DYE:
                dc = DyeColor.YELLOW;
                break;
            case WHITE_DYE:
                dc = DyeColor.WHITE;
                break;
            default:
                break;
        }

        if (dc != null) {
            // Set collar color

            if (wolf.getCollarColor().equals(dc)) {
                plugin.logDebug("Collar color is the same as dye color, returning!");
                return 0; // OK
            }

            dog.setDogColor(dc);
        }
        return 0; // OK
    }

    public int onWolfPlayerInteractPet(Dog dog, ItemStack item, Player player) {
        if (dog == null || item == null || player == null) {
            return 0; // OK
        }

        if (item.getType().equals(Material.AIR)) {
            if (player.isSneaking()) {
                dog.pet(player);
                return 2; // Cancel event
            }
        }
        return 0; // OK
    }

    public int onWolfPlayerInteractRename(Dog dog, ItemStack item, Player player) {
        if (dog == null || item == null || player == null) {
            return 0; // OK
        }

        // Check if the player has a name_tag equipped
        if (item.getType().equals(Material.NAME_TAG) && item.getItemMeta() != null && item.getItemMeta().hasDisplayName()) {
            if (!plugin.allowNametagRename || !dog.getOwnerId().equals(player.getUniqueId())) {
                plugin.logDebug("NametagRename is disabled or not owner trying to rename dog!");
                return 2; // Cancel event
            }

            String displayName = MessageUtils.plain(item.getItemMeta().displayName());
            if (!dog.setDogName(displayName)) {
                MyDog.getLanguageManager().send(player, "pet.invalid-name-tag");
                return 2;
            }
            plugin.logDebug("Köpeğin adı ayarlandı: " + displayName);
            if (player.getGameMode() != GameMode.CREATIVE) {
                item.setAmount(item.getAmount() - 1);
            }
            return 2; // Cancel event
        }
        return 0; // OK
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreedEvent(EntityBreedEvent event) {
        if (!(event.getEntity() instanceof Wolf)
                || !MyDog.getDogManager().isDog(event.getMother().getUniqueId())
                || !MyDog.getDogManager().isDog(event.getFather().getUniqueId())
                || !(event.getBreeder() instanceof Player)) {
            plugin.logDebug("Entity breed return!");
            return;
        }

        Wolf wolf = (Wolf) event.getEntity();
        final Player owner = (Player) event.getBreeder();
        if (!MyDog.getDogManager().canTameMoreDogs(owner)) {
            MyDog.getLanguageManager().send(owner, "pet.tame-limit");
            event.setCancelled(true);
            return;
        }

        // Make the task for getting the doggo, we want it to load in first...
        BukkitRunnable newDogBreed = new BukkitRunnable() {
            @Override
            public void run() {
                if (!wolf.isValid() || !wolf.isTamed()) return;
                if (MyDog.getDogManager().isDog(wolf.getUniqueId())
                        || !MyDog.getCompatibilityManager().canRegister(wolf)) return;
                if (wolf.getOwner() == null || !owner.getUniqueId().equals(wolf.getOwner().getUniqueId())) {
                    wolf.setOwner(owner);
                }
                plugin.logDebug("Running newDogBreed BukkitRunnable...");
                String originalName = MessageUtils.plain(wolf.customName());
                Dog dog = MyDog.getDogManager().newDog(wolf, owner,
                        originalName.isBlank() ? null : originalName, null);
                if (dog == null) {
                    wolf.remove();
                    MyDog.getLanguageManager().send(owner, "pet.tame-limit");
                    return;
                }
                plugin.logDebug("Yeni yavru: " + dog.getDogName() + " - UUID: " + dog.getDogId() + " - Sahip: " + owner.getName());
                Location dogLocation = dog.getDogLocation();
                if (dogLocation != null) plugin.logDebug("Köpek konumu: " + dogLocation);

                if (!dog.updateWolf()) {
                    plugin.logDebug("Yavru özellikleri uygulanamadı; kayıt geri alındı.");
                    MyDog.getDogManager().removeDog(wolf.getUniqueId());
                    return;
                }
                plugin.logDebug("Finished setting custom dog name! Breed sucessfull!");

                MyDog.getLanguageManager().send(owner, "pet.new",
                        "dogName", Component.text(dog.getDogName(), dog.getDogColor()));
            }
        };

        // Run the DoggoMaker task
        newDogBreed.runTaskLater(plugin, 2);
    }

    // package-private
    static void checkForDogs(Entity[] entities) {
        MyDog.getDogManager().runMutationBatch(() -> {
            for (Entity e : entities) {
                if (e != null && e.getType().equals(EntityType.WOLF)) {
                    String customName = "UNKNOWN NAME";
                    Component name = e.customName();
                    if (name != null) {
                        customName = MessageUtils.plain(name);
                    }
                    MyDog.instance().logDebug("There is a wolf in the loaded chunk! Name: " + customName);

                    Wolf dog = (Wolf) e;
                    if (MyDog.getDogManager().isDog(dog.getUniqueId())) {
                        MyDog.instance().logDebug("Updated loaded wolf with health and damage!");
                        Dog storedDog = MyDog.getDogManager().getDog(dog.getUniqueId());
                        if (storedDog != null) {
                            storedDog.saveDogLocation(dog.getLocation());
                            storedDog.updateWolf();
                        }
                    }
                }
            }
        });
    }


//	@EventHandler(priority = EventPriority.HIGHEST)
//	public void onChunkPopulate(ChunkPopulateEvent event)
//	{
//		checkChunkDogs(event.getChunk());
//	}

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        checkForDogs(event.getEntities().toArray(Entity[]::new));
        MyDog.getTeleportationManager().onEntitiesLoaded(event.getChunk(), event.getEntities());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        MyDog.getDogManager().runMutationBatch(() -> {
            for (Entity entity : event.getEntities()) {
                if (!(entity instanceof Wolf)) continue;
                Dog dog = MyDog.getDogManager().getDog(entity.getUniqueId());
                if (dog != null) dog.saveDogLocation(entity.getLocation());
            }
        });
        if (!plugin.automaticTeleportation) return;
        MyDog.getTeleportationManager().teleportEntities(event.getEntities(), null, "EntityUnload");
    }

    // If the player is teleporting, this would be used in regions that might be loaded already by other players, or spawn regions
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (!plugin.automaticTeleportation) {
            return;
        }

        Player player = event.getPlayer();

        List<Entity> entities = new ArrayList<>();

        // Check whether the player has any dogs
        for (Dog dog : MyDog.getDogManager().getAliveDogs(player.getUniqueId())) {
            Wolf wolf = (Wolf) plugin.getServer().getEntity(dog.getDogId());
            if (wolf != null && !wolf.isSilent()) {
                entities.add(wolf);
            }
        }

        MyDog.getTeleportationManager().teleportEntities(entities, event.getTo(), "PlayerTeleport");

    }

    // When a dog enters a portal, deny the teleport, since it's annoying
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPortalTeleport(EntityPortalEvent event) {
        if (!plugin.automaticTeleportation) {
            return;
        }

        Entity entity = event.getEntity();

        if (MyDog.getDogManager().isDog(entity.getUniqueId())) {
            // Make sure that the portal isn't the end portal... pretty sure there's lava under that lol
            if (event.getTo() != null && event.getTo().getWorld() != null) {
                if (event.getTo().getWorld().getEnvironment() != World.Environment.THE_END) {
                    MyDog.instance().logDebug("Stopped a dog from teleporting through a portal.");
                    event.setCancelled(true);
                }
            }
        }
    }
}
