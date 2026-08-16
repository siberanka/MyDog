package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.objects.LevelFactory.Level;
import dk.fido2603.mydog.update.UpdateChecker;
import dk.fido2603.mydog.utils.RegistryUtils;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.util.StringUtil;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;

public final class CommandManager {
    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");
    private static final double MAX_TRADE_PRICE = 1_000_000_000_000D;
    private static final Set<CommandSettings.Action> DOG_SELECTOR_ACTIONS = Set.of(
            CommandSettings.Action.STATS, CommandSettings.Action.HEAL, CommandSettings.Action.COME_HERE,
            CommandSettings.Action.SIT, CommandSettings.Action.STAND, CommandSettings.Action.ATTACK,
            CommandSettings.Action.DEFENCE, CommandSettings.Action.CALM, CommandSettings.Action.RENAME, CommandSettings.Action.SET_ID,
            CommandSettings.Action.PUT_DOWN, CommandSettings.Action.FREE, CommandSettings.Action.SET_LEVEL,
            CommandSettings.Action.TRADE);
    private static final Set<CommandSettings.Action> ALL_SELECTOR_ACTIONS = Set.of(
            CommandSettings.Action.HEAL, CommandSettings.Action.COME_HERE, CommandSettings.Action.SIT,
            CommandSettings.Action.STAND, CommandSettings.Action.ATTACK, CommandSettings.Action.DEFENCE,
            CommandSettings.Action.CALM, CommandSettings.Action.PUT_DOWN, CommandSettings.Action.FREE);

    private final MyDog plugin;
    private final DogHealingService healingService;
    private volatile CommandSettings settings = CommandSettings.defaultsOnly();
    private Command registeredCommand;
    private AutoCloseable tabCompletionOrderer;

    public CommandManager(MyDog plugin) {
        this.plugin = plugin;
        this.healingService = new DogHealingService(plugin);
    }

    public void reloadConfiguration(FileConfiguration config) {
        CommandMap commandMap = plugin.getServer().getCommandMap();
        unregisterDynamicCommand(commandMap);

        settings = CommandSettings.load(config, message -> plugin.getLogger().warning(message));
        initializeTabCompletionOrderer();
        String dynamicName;
        LinkedHashSet<String> aliases = new LinkedHashSet<>();
        if (settings.main().equals("köpek")) {
            if (settings.aliases().isEmpty()) return;
            dynamicName = settings.aliases().getFirst();
            aliases.addAll(settings.aliases().subList(1, settings.aliases().size()));
        } else {
            dynamicName = settings.main();
            aliases.addAll(settings.aliases());
        }
        aliases.remove(dynamicName);
        registeredCommand = new ConfiguredDogCommand(dynamicName, List.copyOf(aliases));
        boolean directNameRegistered = commandMap.register("köpek", registeredCommand);
        if (!directNameRegistered) {
            plugin.getLogger().warning("/" + dynamicName
                    + " başka bir eklenti tarafından kullanılıyor; /köpek:" + dynamicName
                    + " ve çakışmayan takma adlar kullanılabilir.");
        }
    }

    public void writeConfiguration(FileConfiguration config) {
        settings.write(config);
    }

    public void close() {
        unregisterDynamicCommand(plugin.getServer().getCommandMap());
        closeTabCompletionOrderer();
    }

    private void unregisterDynamicCommand(CommandMap commandMap) {
        if (registeredCommand == null) return;
        Command command = registeredCommand;
        unregisterCommand(commandMap, command);
        registeredCommand = null;
    }

    static void unregisterCommand(CommandMap commandMap, Command command) {
        command.unregister(commandMap);
        Map<String, Command> knownCommands = commandMap.getKnownCommands();
        List<String> registrations = knownCommands.entrySet().stream()
                .filter(entry -> entry.getValue() == command)
                .map(Map.Entry::getKey)
                .toList();
        // Paper 26.x exposes a Brigadier-backed map whose entry iterator cannot remove entries.
        // Removing each captured key through Map.remove(key, value) updates both that map and
        // older mutable SimpleCommandMap implementations without depending on internals.
        registrations.forEach(key -> knownCommands.remove(key, command));
    }

    public Map<String, Component> languagePlaceholders() {
        Map<String, Component> values = new LinkedHashMap<>();
        values.put("command", Component.text(settings.main()));
        values.put("help", label(CommandSettings.Action.HELP));
        values.put("dogs", label(CommandSettings.Action.DOGS));
        values.put("stats", label(CommandSettings.Action.STATS));
        values.put("heal", label(CommandSettings.Action.HEAL));
        values.put("comeHere", label(CommandSettings.Action.COME_HERE));
        values.put("attack", label(CommandSettings.Action.ATTACK));
        values.put("defence", label(CommandSettings.Action.DEFENCE));
        values.put("calm", label(CommandSettings.Action.CALM));
        values.put("sit", label(CommandSettings.Action.SIT));
        values.put("stand", label(CommandSettings.Action.STAND));
        values.put("rename", label(CommandSettings.Action.RENAME));
        values.put("free", label(CommandSettings.Action.FREE));
        values.put("putDown", label(CommandSettings.Action.PUT_DOWN));
        values.put("setId", label(CommandSettings.Action.SET_ID));
        values.put("setLevel", label(CommandSettings.Action.SET_LEVEL));
        values.put("trade", label(CommandSettings.Action.TRADE));
        values.put("accept", label(CommandSettings.Action.ACCEPT));
        values.put("deny", label(CommandSettings.Action.DENY));
        values.put("reload", label(CommandSettings.Action.RELOAD));
        values.put("save", label(CommandSettings.Action.SAVE));
        values.put("update", label(CommandSettings.Action.UPDATE));
        return Map.copyOf(values);
    }

    private Component label(CommandSettings.Action action) {
        return Component.text(settings.primary(action));
    }

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            showOverview(sender);
            return true;
        }

        CommandSettings.Action action = settings.action(args[0]);
        if (action == null) {
            reply(sender, "general.unknown-command");
            return true;
        }
        switch (action) {
            case HELP -> showHelp(sender);
            case RELOAD -> reload(sender);
            case SAVE -> save(sender);
            case UPDATE -> checkUpdate(sender);
            case DOGS -> withPlayer(sender, "mydog.dogs", player -> listDogs(player, sender));
            case PUT_DOWN -> withDogs(sender, args, "mydog.putdown", 513, this::putDown);
            case FREE -> withDogs(sender, args, "mydog.free", 513, this::release);
            case STATS -> withDog(sender, args, "mydog.stats", this::showStats);
            case HEAL -> withDogs(sender, args, "mydog.heal", this::heal);
            case COME_HERE -> withDogs(sender, args, "mydog.comehere", this::comeHere);
            case SIT -> withDogs(sender, args, "mydog.sit", (player, dogs) -> setSitting(sender, dogs, true));
            case STAND -> withDogs(sender, args, "mydog.sit", (player, dogs) -> setSitting(sender, dogs, false));
            case ATTACK -> withDogs(sender, args, "mydog.togglemode", (player, dogs) -> setAttackMode(sender, dogs, true));
            case DEFENCE -> withDogs(sender, args, "mydog.togglemode", (player, dogs) -> setAttackMode(sender, dogs, false));
            case CALM -> withDogs(sender, args, "mydog.calm", 513, (player, dogs) -> calm(player, dogs));
            case RENAME -> rename(sender, args);
            case SET_ID -> setIdentifier(sender, args);
            case SET_LEVEL -> setLevel(sender, args);
            case TRADE -> trade(sender, args);
            case ACCEPT -> acceptTrade(sender);
            case DENY -> denyTrade(sender);
        }
        return true;
    }

    private void showOverview(CommandSender sender) {
        send(sender, "overview.title", "version", plugin.getPluginMeta().getVersion());
        if (sender instanceof Player player) {
            send(sender, "overview.dog-count", "count", MyDog.getDogManager().dogsOwned(player));
        }
        send(sender, "overview.help-hint");
    }

    private void showHelp(CommandSender sender) {
        send(sender, "help.title");
        help(sender, "mydog.help", "help.yardım");
        help(sender, "mydog.dogs", "help.liste");
        help(sender, "mydog.stats", "help.durum");
        help(sender, "mydog.heal", "help.iyileştir");
        help(sender, "mydog.comehere", "help.çağır");
        help(sender, "mydog.sit", "help.otur");
        help(sender, "mydog.togglemode", "help.kip");
        help(sender, "mydog.calm", "help.sakinleştir");
        help(sender, "mydog.rename", "help.adlandır");
        help(sender, "mydog.setid", "help.kimlik");
        help(sender, "mydog.putdown", "help.uyut");
        help(sender, "mydog.free", "help.özgür");
        help(sender, "mydog.trade", "help.takas");
        help(sender, "mydog.trade", "help.takas-yanıt");
        help(sender, "mydog.editlevel", "help.seviye");
        help(sender, "mydog.update", "help.güncelleme");
        help(sender, "mydog.reload", "help.yenile");
        help(sender, "mydog.save", "help.kaydet");
    }

    private void help(CommandSender sender, String permission, String key) {
        if (sender.hasPermission(permission)) send(sender, key);
    }

    private void reload(CommandSender sender) {
        if (!requirePermission(sender, "mydog.reload")) return;
        plugin.reloadSettings();
        plugin.restartUpdateChecker();
        reply(sender, "command.reload-success");
    }

    private void save(CommandSender sender) {
        if (!requirePermission(sender, "mydog.save")) return;
        plugin.saveSettings();
        reply(sender, "command.save-success");
    }

    private void checkUpdate(CommandSender sender) {
        if (!requirePermission(sender, "mydog.update")) return;
        if (!plugin.isUpdateCheckEnabled() || plugin.getUpdateChecker() == null) {
            reply(sender, "command.update-disabled");
            return;
        }
        reply(sender, "command.update-checking");
        plugin.getUpdateChecker().checkNow().thenAccept(result -> {
            if (!plugin.isEnabled()) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> sendUpdateResult(sender, result));
        });
    }

    private void sendUpdateResult(CommandSender sender, UpdateChecker.Result result) {
        if (result.updateAvailable()) {
            reply(sender, "command.update-available", "version", result.latestVersion(),
                    "url", UpdateChecker.RELEASES_URI);
        } else if (result.failed()) {
            reply(sender, "command.update-failed");
        } else {
            reply(sender, "command.update-current");
        }
    }

    private void listDogs(Player player, CommandSender sender) {
        List<Dog> dogs = sortedDogs(player);
        send(sender, "command.list-title");
        if (dogs.isEmpty()) {
            send(sender, "command.list-empty");
            return;
        }
        DecimalFormat decimal = new DecimalFormat("0.#");
        for (Dog dog : dogs) {
            Wolf wolf = dog.getWolf();
            Component health = Component.empty();
            if (wolf != null) {
                AttributeInstance maximum = wolf.getAttribute(RegistryUtils.maxHealth());
                double maxHealth = maximum == null ? wolf.getHealth() : maximum.getValue();
                health = plugin.getLanguageManager().message("command.list-health",
                        "health", decimal.format(wolf.getHealth()), "maxHealth", decimal.format(maxHealth));
            }
            send(sender, "command.list-entry", "id", dog.getIdentifier(),
                    "dogName", Component.text(dog.getDogName(), dog.getDogColor()), "health", health);
        }
    }

    private void putDown(Player player, List<Dog> dogs) {
        int killed = 0;
        int unloaded = 0;
        int failed = 0;
        int examined = 0;
        boolean limitReached = false;
        for (Dog dog : dogs) {
            if (examined++ >= 512) {
                limitReached = true;
                break;
            }
            if (!player.getUniqueId().equals(dog.getOwnerId())) {
                failed++;
                continue;
            }
            Wolf wolf = dog.getWolf();
            if (wolf == null || !wolf.isValid() || wolf.isDead()) {
                unloaded++;
                continue;
            }
            try {
                wolf.setHealth(0.0D);
                if (wolf.isDead() || !MyDog.getDogManager().isDog(dog.getDogId())) killed++;
                else failed++;
            } catch (RuntimeException exception) {
                failed++;
                plugin.getDiagnostics().error("PUTDOWN_HEALTH_APPLY_FAILED",
                        "Köpek uyutma sırasında sağlık sıfırlanamadı; kayıt korunuyor.",
                        Map.of("playerUuid", player.getUniqueId(), "wolfUuid", dog.getDogId()), exception);
            }
        }
        if (killed > 0) reply(player, "command.putdown-result", "count", killed);
        if (unloaded > 0) reply(player, "command.putdown-unloaded-count", "count", unloaded);
        if (failed > 0) reply(player, "command.putdown-failed-count", "count", failed);
        if (killed == 0 && unloaded == 0 && failed == 0) reply(player, "command.putdown-none");
        if (limitReached) reply(player, "command.putdown-limit");
    }

    private void release(Player player, List<Dog> dogs) {
        int released = 0;
        int unloaded = 0;
        int failed = 0;
        int examined = 0;
        boolean limitReached = false;
        Dog singleReleasedDog = null;
        for (Dog dog : dogs) {
            if (examined++ >= 512) {
                limitReached = true;
                break;
            }
            if (!player.getUniqueId().equals(dog.getOwnerId())) {
                failed++;
                continue;
            }
            Wolf wolf = dog.getWolf();
            if (wolf == null || !wolf.isValid() || wolf.isDead()) {
                unloaded++;
                continue;
            }
            try {
                wolf.customName(null);
                wolf.setCustomNameVisible(false);
                wolf.setSitting(false);
                wolf.setTamed(false);
                if (MyDog.getDogManager().removeDog(dog.getDogId(), false)) {
                    released++;
                    singleReleasedDog = dog;
                } else {
                    failed++;
                }
            } catch (RuntimeException exception) {
                failed++;
                if (MyDog.getDogManager().isDog(dog.getDogId())) {
                    try {
                        wolf.setTamed(true);
                        wolf.setOwner(player);
                        dog.setDogCustomName();
                    } catch (RuntimeException rollbackException) {
                        exception.addSuppressed(rollbackException);
                    }
                }
                plugin.getDiagnostics().error("RELEASE_DOG_FAILED",
                        "Köpek özgür bırakılırken işlem tamamlanamadı; kayıt korundu.",
                        Map.of("playerUuid", player.getUniqueId(), "wolfUuid", dog.getDogId()), exception);
            }
        }
        if (released > 0) MyDog.getDogManager().save();
        if (released == 1 && dogs.size() == 1) {
            reply(player, "command.release-success", "dogName",
                    Component.text(singleReleasedDog.getDogName(), singleReleasedDog.getDogColor()));
        } else if (released > 0) {
            reply(player, "command.release-result", "count", released);
        }
        if (unloaded > 0) reply(player, "command.release-unloaded-count", "count", unloaded);
        if (failed > 0) reply(player, "command.release-failed-count", "count", failed);
        if (released == 0 && unloaded == 0 && failed == 0) reply(player, "command.release-none");
        if (limitReached) reply(player, "command.release-limit");
    }

    private void setSitting(CommandSender sender, List<Dog> dogs, boolean sitting) {
        int changed = 0;
        for (Dog dog : dogs) {
            if (dog.getWolf() != null) {
                dog.sit(sitting);
                changed++;
            }
        }
        reply(sender, "command.sitting-result", "count", changed,
                "state", plugin.getLanguageManager().message(sitting ? "command.sitting" : "command.standing"));
    }

    private void heal(Player player, List<Dog> dogs) {
        DogHealingService.Result result = healingService.heal(player, dogs);
        if (result.invalidMaterial()) {
            reply(player, "command.heal-material-required");
            return;
        }
        if (result.healedDogs() == 0) {
            if (result.inventoryChanged()) reply(player, "command.heal-inventory-changed");
            else if (result.blockedDogs() > 0) reply(player, "command.heal-blocked");
            else reply(player, "command.heal-none");
            if (result.unloadedDogs() > 0) {
                reply(player, "command.heal-unloaded", "count", result.unloadedDogs());
            }
            return;
        }

        DecimalFormat decimal = new DecimalFormat("0.#");
        reply(player, "command.heal-result", "count", result.healedDogs(),
                "items", result.consumedItems(), "health", decimal.format(result.restoredHealth()));
        if (result.materialsExhausted()) reply(player, "command.heal-materials-exhausted");
        if (result.unloadedDogs() > 0) {
            reply(player, "command.heal-unloaded", "count", result.unloadedDogs());
        }
        if (result.blockedDogs() > 0) {
            reply(player, "command.heal-blocked-count", "count", result.blockedDogs());
        }
        if (result.inventoryChanged()) reply(player, "command.heal-inventory-changed");
        if (result.operationLimitReached()) reply(player, "command.heal-operation-limit");
    }

    private void setAttackMode(CommandSender sender, List<Dog> dogs, boolean attacking) {
        MyDog.getDogManager().runMutationBatch(() -> {
            for (Dog dog : dogs) dog.setAngryMode(attacking);
        });
        reply(sender, "command.mode-result", "count", dogs.size(),
                "mode", plugin.getLanguageManager().message(attacking ? "command.attack-mode" : "command.defence-mode"));
    }

    private void calm(Player player, List<Dog> dogs) {
        int limit = Math.min(dogs.size(), 512);
        int[] calmed = {0};
        int[] failed = {0};
        MyDog.getDogManager().runMutationBatch(() -> {
            for (int index = 0; index < limit; index++) {
                Dog dog = dogs.get(index);
                try {
                    dog.setAngryMode(false);
                    Wolf wolf = dog.getWolf();
                    if (wolf != null && wolf.getTarget() != null) wolf.setTarget(null);
                    calmed[0]++;
                } catch (RuntimeException | LinkageError exception) {
                    failed[0]++;
                    plugin.getDiagnostics().errorRateLimited("calm-" + dog.getDogId(), 60_000L,
                            "CALM_DOG_FAILED", "Köpek sakinleştirilirken hedef veya kip temizlenemedi.",
                            Map.of("playerUuid", player.getUniqueId(), "wolfUuid", dog.getDogId()), exception);
                }
            }
        });
        if (calmed[0] > 0) reply(player, "command.calm-result", "count", calmed[0]);
        if (failed[0] > 0) reply(player, "command.calm-failed", "count", failed[0]);
        if (dogs.size() > 512) reply(player, "command.calm-limit");
    }

    private void showStats(Player player, Dog dog) {
        DecimalFormat decimal = new DecimalFormat("0.#");
        send(player, "command.stats-title", "dogName", Component.text(dog.getDogName(), dog.getDogColor()));
        send(player, "command.stats-id", "id", dog.getIdentifier());
        send(player, "command.stats-level", "level", dog.getLevel());
        send(player, "command.stats-experience", "experience", dog.getExperience());
        Wolf wolf = dog.getWolf();
        if (wolf != null) {
            AttributeInstance maximum = wolf.getAttribute(RegistryUtils.maxHealth());
            AttributeInstance damage = wolf.getAttribute(RegistryUtils.attackDamage());
            send(player, "command.stats-health", "health", decimal.format(wolf.getHealth()),
                    "maxHealth", decimal.format(maximum == null ? wolf.getHealth() : maximum.getValue()));
            send(player, "command.stats-damage", "damage", decimal.format(damage == null ? 0.0D : damage.getValue()));
        }
        Location location = dog.getDogLocation();
        if (location != null) {
            Component world = location.getWorld() == null
                    ? plugin.getLanguageManager().message("command.unknown-world")
                    : Component.text(location.getWorld().getName());
            send(player, "command.stats-location", "world", world,
                    "x", decimal.format(location.getX()), "y", decimal.format(location.getY()),
                    "z", decimal.format(location.getZ()));
        }
    }

    private void comeHere(Player player, List<Dog> dogs) {
        MyDog.getTeleportationManager().summonDogs(player, dogs, result -> {
            if (!player.isOnline()) return;
            if (result.alreadyRunning()) {
                reply(player, "command.comehere-running");
                return;
            }
            if (result.noSafeLocation()) {
                reply(player, "command.comehere-blocked-destination");
                if (result.searchContinues()) reply(player, "command.comehere-running");
                return;
            }
            if (result.teleported() == 0) {
                if (!result.searchContinues()) reply(player, "command.comehere-none");
            } else {
                int alreadyLoaded = result.teleported() - result.recoveredTeleported();
                if (alreadyLoaded > 0) reply(player, "command.comehere-success", "count", alreadyLoaded);
            }
            if (result.blocked() > 0) reply(player, "command.comehere-blocked", "count", result.blocked());
            if (result.failedLoads() > 0) {
                reply(player, "command.comehere-load-failed", "count", result.failedLoads());
            }
            if (result.limitReached()) reply(player, "command.comehere-limit");
            if (result.searchContinues()) reply(player, "command.comehere-running");
        });
    }

    private void rename(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.rename", player -> {
            if (args.length < 3) {
                reply(sender, "command.rename-usage");
                return;
            }
            Dog dog = findDog(player, args[1]);
            if (dog == null) return;
            String name = String.join(" ", List.of(args).subList(2, args.length)).trim();
            if (!dog.setDogName(name)) {
                reply(sender, "command.invalid-name");
                return;
            }
            reply(sender, "command.rename-success", "dogName", Component.text(dog.getDogName(), dog.getDogColor()));
        });
    }

    private void setIdentifier(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.setid", player -> {
            if (args.length != 3) {
                reply(sender, "command.identifier-usage");
                return;
            }
            Dog dog = findDog(player, args[1]);
            Integer identifier = positiveInteger(args[2]);
            if (dog == null || identifier == null) {
                if (identifier == null) reply(sender, "command.invalid-identifier");
                return;
            }
            if (!MyDog.getDogManager().setNewId(dog, identifier)) reply(sender, "command.identifier-failed");
            else reply(sender, "command.identifier-success", "id", identifier);
        });
    }

    private void setLevel(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.editlevel", player -> {
            if (args.length != 3) {
                reply(sender, "command.level-usage");
                return;
            }
            Dog dog = findDog(player, args[1]);
            Integer level = positiveInteger(args[2]);
            if (dog == null || level == null) {
                if (level == null) reply(sender, "command.invalid-level");
                return;
            }
            Map<Integer, Level> levels = plugin.dogLevels;
            if (!levels.containsKey(level)) {
                reply(sender, "command.undefined-level");
                return;
            }
            dog.setLevel(level);
            dog.updateWolf();
            MyDog.getDogManager().save();
            reply(sender, "command.level-success", "level", level);
        });
    }

    private void trade(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.trade", seller -> {
            if (args.length < 3 || args.length > 4) {
                reply(sender, "command.trade-usage");
                return;
            }
            Dog dog = findDog(seller, args[1]);
            Player receiver = plugin.getServer().getPlayerExact(args[2]);
            if (dog == null) return;
            if (receiver == null || receiver.equals(seller)) {
                reply(sender, "command.invalid-receiver");
                return;
            }
            double price = 0.0D;
            if (args.length == 4) {
                try {
                    price = Double.parseDouble(args[3]);
                } catch (NumberFormatException ignored) {
                    reply(sender, "command.invalid-price");
                    return;
                }
            }
            if (!Double.isFinite(price) || price < 0.0D || price > MAX_TRADE_PRICE) {
                reply(sender, "command.price-out-of-range", "maximum", MAX_TRADE_PRICE);
                return;
            }
            if (!receiver.hasPermission("mydog.trade") || !MyDog.getDogManager().canTameMoreDogs(receiver)) {
                reply(sender, "command.receiver-unavailable");
                return;
            }
            if (price > 0.0D && MyDog.getEconomy() == null) {
                reply(sender, "command.economy-required");
                return;
            }
            if (!MyDog.getDogManager().handleNewTrade(dog, receiver, price)) {
                reply(sender, "command.trade-create-failed");
                return;
            }
            Component priceText = price == 0.0D
                    ? plugin.getLanguageManager().message("command.free-price")
                    : plugin.getLanguageManager().message("command.paid-price", "price", price);
            send(receiver, "command.trade-offer", "seller", seller.getName(),
                    "dogName", Component.text(dog.getDogName(), dog.getDogColor()), "price", priceText);
            reply(sender, "command.trade-sent");
        });
    }

    private void acceptTrade(CommandSender sender) {
        withPlayer(sender, "mydog.trade", receiver -> {
            UUID sellerId = MyDog.getDogManager().getTradeSeller(receiver.getUniqueId());
            if (sellerId == null) {
                reply(sender, "command.trade-not-found");
                return;
            }
            if (!MyDog.getDogManager().acceptTrade(receiver)) {
                reply(sender, "command.trade-accept-failed");
                return;
            }
            reply(sender, "command.trade-complete");
            Player seller = plugin.getServer().getPlayer(sellerId);
            if (seller != null) reply(seller, "command.trade-accepted-seller", "player", receiver.getName());
        });
    }

    private void denyTrade(CommandSender sender) {
        withPlayer(sender, "mydog.trade", receiver -> {
            UUID sellerId = MyDog.getDogManager().getTradeSeller(receiver.getUniqueId());
            if (!MyDog.getDogManager().denyTrade(receiver)) {
                reply(sender, "command.trade-not-found");
                return;
            }
            reply(sender, "command.trade-denied");
            Player seller = sellerId == null ? null : plugin.getServer().getPlayer(sellerId);
            if (seller != null) reply(seller, "command.trade-denied-seller", "player", receiver.getName());
        });
    }

    private void withDog(CommandSender sender, String[] args, String permission, DogAction action) {
        withPlayer(sender, permission, player -> {
            if (args.length != 2) {
                reply(sender, "command.dog-id-required");
                return;
            }
            Dog dog = findDog(player, args[1]);
            if (dog != null) action.run(player, dog);
        });
    }

    private void withDogs(CommandSender sender, String[] args, String permission, DogsAction action) {
        withDogs(sender, args, permission, Integer.MAX_VALUE, action);
    }

    private void withDogs(CommandSender sender, String[] args, String permission, int allLimit, DogsAction action) {
        withPlayer(sender, permission, player -> {
            if (args.length != 2) {
                reply(sender, "command.dog-id-or-all-required");
                return;
            }
            List<Dog> dogs;
            if (normalize(args[1]).equals("tümü")) {
                dogs = sortedDogs(player);
                if (dogs.size() > allLimit) dogs = new ArrayList<>(dogs.subList(0, allLimit));
            } else {
                Dog dog = findDog(player, args[1]);
                if (dog == null) return;
                dogs = List.of(dog);
            }
            if (dogs.isEmpty()) reply(sender, "command.list-empty");
            else action.run(player, dogs);
        });
    }

    private void withPlayer(CommandSender sender, String permission, PlayerAction action) {
        if (!(sender instanceof Player player)) {
            reply(sender, "general.player-only");
            return;
        }
        if (!requirePermission(sender, permission)) return;
        action.run(player);
    }

    private Dog findDog(Player player, String value) {
        Integer identifier = dogIdentifier(value);
        if (identifier == null) {
            reply(player, "command.invalid-dog-id");
            return null;
        }
        Dog dog = MyDog.getDogManager().getDog(identifier, player.getUniqueId());
        if (dog == null) reply(player, "command.dog-not-owned");
        return dog;
    }

    private List<Dog> sortedDogs(Player player) {
        List<Dog> dogs = new ArrayList<>(MyDog.getDogManager().getDogs(player.getUniqueId()));
        dogs.sort(Comparator.comparingInt(Dog::getIdentifier));
        return dogs;
    }

    private boolean requirePermission(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) return true;
        reply(sender, "general.no-permission");
        return false;
    }

    private static Integer positiveInteger(String value) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Integer dogIdentifier(String value) {
        if (value == null) return null;
        int separator = value.indexOf(':');
        if (separator == 0 || separator == value.length() - 1) return null;
        return positiveInteger(separator < 0 ? value : value.substring(0, separator));
    }

    static String dogSuggestion(int identifier, String dogName) {
        String safeName = dogName == null ? "" : dogName.strip()
                .replace(':', '_').replaceAll("\\s+", "_");
        return identifier + ":" + safeName;
    }

    private static String normalize(String value) {
        return value.toLowerCase(TURKISH);
    }

    private void send(CommandSender sender, String key, Object... replacements) {
        plugin.getLanguageManager().send(sender, key, replacements);
    }

    private void reply(CommandSender sender, String key, Object... replacements) {
        sender.sendMessage(plugin.getLanguageManager().message("general.prefix")
                .append(plugin.getLanguageManager().message(key, replacements)));
    }

    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) return Collections.emptyList();
        List<String> candidates = new ArrayList<>();
        if (args.length == 1) {
            addIfPermitted(sender, candidates, "mydog.help", CommandSettings.Action.HELP);
            addIfPermitted(sender, candidates, "mydog.dogs", CommandSettings.Action.DOGS);
            addIfPermitted(sender, candidates, "mydog.stats", CommandSettings.Action.STATS);
            addIfPermitted(sender, candidates, "mydog.heal", CommandSettings.Action.HEAL);
            addIfPermitted(sender, candidates, "mydog.comehere", CommandSettings.Action.COME_HERE);
            addIfPermitted(sender, candidates, "mydog.sit", CommandSettings.Action.SIT, CommandSettings.Action.STAND);
            addIfPermitted(sender, candidates, "mydog.togglemode", CommandSettings.Action.ATTACK, CommandSettings.Action.DEFENCE);
            addIfPermitted(sender, candidates, "mydog.calm", CommandSettings.Action.CALM);
            addIfPermitted(sender, candidates, "mydog.rename", CommandSettings.Action.RENAME);
            addIfPermitted(sender, candidates, "mydog.setid", CommandSettings.Action.SET_ID);
            addIfPermitted(sender, candidates, "mydog.putdown", CommandSettings.Action.PUT_DOWN);
            addIfPermitted(sender, candidates, "mydog.free", CommandSettings.Action.FREE);
            addIfPermitted(sender, candidates, "mydog.trade", CommandSettings.Action.TRADE, CommandSettings.Action.ACCEPT, CommandSettings.Action.DENY);
            addIfPermitted(sender, candidates, "mydog.editlevel", CommandSettings.Action.SET_LEVEL);
            addIfPermitted(sender, candidates, "mydog.update", CommandSettings.Action.UPDATE);
            addIfPermitted(sender, candidates, "mydog.reload", CommandSettings.Action.RELOAD);
            addIfPermitted(sender, candidates, "mydog.save", CommandSettings.Action.SAVE);
        } else if (sender instanceof Player player && args.length == 2) {
            CommandSettings.Action action = settings.action(args[0]);
            if (usesDogSelector(action)) {
                for (Dog dog : sortedDogs(player)) {
                    candidates.add(dogSuggestion(dog.getIdentifier(), dog.getDogName()));
                }
                if (supportsAll(action)) {
                    candidates.add("tümü");
                }
            }
        } else if (args.length == 3 && settings.action(args[0]) == CommandSettings.Action.TRADE) {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                if (!player.equals(sender)) candidates.add(player.getName());
            }
        }
        List<String> completions = new ArrayList<>();
        StringUtil.copyPartialMatches(args[args.length - 1], candidates, completions);
        Collections.sort(completions);
        return completions;
    }

    private void initializeTabCompletionOrderer() {
        if (tabCompletionOrderer != null) return;
        org.bukkit.plugin.Plugin packetEvents = plugin.getServer().getPluginManager().getPlugin("packetevents");
        if (packetEvents == null || !packetEvents.isEnabled()) return;
        try {
            tabCompletionOrderer = new PacketEventsTabCompletionOrderer(this::isAllSelectorCompletionRequest);
        } catch (RuntimeException | LinkageError exception) {
            plugin.getDiagnostics().errorRateLimited("tabcomplete-packetevents", 60_000L,
                    "COMMAND_TAB_COMPLETION_ORDER_FALLBACK",
                    "PacketEvents tab tamamlama sırası uygulanamadı; standart Brigadier sırası kullanılacak.",
                    Map.of("packetEventsVersion", packetEvents.getPluginMeta().getVersion()), exception);
        }
    }

    private void closeTabCompletionOrderer() {
        if (tabCompletionOrderer == null) return;
        try {
            tabCompletionOrderer.close();
        } catch (Exception exception) {
            plugin.getDiagnostics().error("COMMAND_TAB_COMPLETION_ORDER_CLOSE_FAILED",
                    "PacketEvents tab tamamlama dinleyicisi kapatılamadı.", Map.of(), exception);
        } finally {
            tabCompletionOrderer = null;
        }
    }

    boolean isAllSelectorCompletionRequest(String input) {
        return isAllSelectorCompletionRequest(input, settings);
    }

    static boolean isAllSelectorCompletionRequest(String input, CommandSettings currentSettings) {
        if (input == null) return false;
        String commandLine = input.startsWith("/") ? input.substring(1) : input;
        int firstSpace = commandLine.indexOf(' ');
        if (firstSpace <= 0) return false;
        String root = normalize(commandLine.substring(0, firstSpace));
        int namespace = root.indexOf(':');
        if (namespace >= 0) root = root.substring(namespace + 1);
        if (!root.equals(currentSettings.main()) && !currentSettings.aliases().contains(root)) return false;

        String arguments = commandLine.substring(firstSpace + 1);
        int secondSpace = arguments.indexOf(' ');
        if (secondSpace <= 0 || arguments.substring(secondSpace + 1).contains(" ")) return false;
        return supportsAll(currentSettings.action(arguments.substring(0, secondSpace)));
    }

    static boolean supportsAll(CommandSettings.Action action) {
        return ALL_SELECTOR_ACTIONS.contains(action);
    }

    static boolean usesDogSelector(CommandSettings.Action action) {
        return DOG_SELECTOR_ACTIONS.contains(action);
    }

    private void addIfPermitted(CommandSender sender, List<String> target, String permission,
                                CommandSettings.Action... actions) {
        if (!sender.hasPermission(permission)) return;
        for (CommandSettings.Action action : actions) target.addAll(settings.labels(action));
    }

    @FunctionalInterface
    private interface PlayerAction {
        void run(Player player);
    }

    @FunctionalInterface
    private interface DogAction {
        void run(Player player, Dog dog);
    }

    @FunctionalInterface
    private interface DogsAction {
        void run(Player player, List<Dog> dogs);
    }

    private final class ConfiguredDogCommand extends Command {
        private ConfiguredDogCommand(String name, List<String> aliases) {
            super(name, "MyDog", "/" + name + " " + settings.primary(CommandSettings.Action.HELP), aliases);
        }

        @Override
        public boolean execute(CommandSender sender, String commandLabel, String[] args) {
            try {
                return onCommand(sender, this, commandLabel, args);
            } catch (RuntimeException | Error throwable) {
                plugin.getDiagnostics().error("COMMAND_EXECUTION_FAILED",
                        "MyDog komutu çalıştırılırken beklenmeyen bir hata oluştu.",
                        commandContext(sender, commandLabel, args), throwable);
                throw throwable;
            }
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
            try {
                return onTabComplete(sender, this, alias, args);
            } catch (RuntimeException | Error throwable) {
                plugin.getDiagnostics().error("COMMAND_TAB_COMPLETION_FAILED",
                        "MyDog komut önerileri hazırlanırken beklenmeyen bir hata oluştu.",
                        commandContext(sender, alias, args), throwable);
                throw throwable;
            }
        }

        private Map<String, Object> commandContext(CommandSender sender, String label, String[] args) {
            Map<String, Object> context = new LinkedHashMap<>();
            context.put("sender", sender.getName());
            context.put("senderType", sender.getClass().getName());
            context.put("commandLabel", label);
            context.put("subcommand", args.length == 0 ? "<none>" : args[0]);
            context.put("argumentCount", args.length);
            return context;
        }
    }
}
