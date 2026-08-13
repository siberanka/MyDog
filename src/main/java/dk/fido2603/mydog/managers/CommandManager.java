package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import dk.fido2603.mydog.objects.Dog;
import dk.fido2603.mydog.objects.LevelFactory.Level;
import dk.fido2603.mydog.update.UpdateChecker;
import dk.fido2603.mydog.utils.MessageUtils;
import dk.fido2603.mydog.utils.RegistryUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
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

public final class CommandManager {
    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");
    private static final Component PREFIX = Component.text("[MyDog] ", NamedTextColor.AQUA);
    private static final double MAX_TRADE_PRICE = 1_000_000_000_000D;

    private final MyDog plugin;

    public CommandManager(MyDog plugin) {
        this.plugin = plugin;
    }

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equals("köpek")) return true;
        if (args.length == 0) {
            showOverview(sender);
            return true;
        }

        String subCommand = normalize(args[0]);
        switch (subCommand) {
            case "yardım" -> showHelp(sender);
            case "yenile" -> reload(sender);
            case "kaydet" -> save(sender);
            case "güncelleme" -> checkUpdate(sender);
            case "liste", "köpekler" -> withPlayer(sender, "mydog.dogs", player -> listDogs(player, sender));
            case "uyut" -> withDog(sender, args, "mydog.putdown", this::putDown);
            case "özgür" -> withDog(sender, args, "mydog.free", this::release);
            case "durum", "istatistik" -> withDog(sender, args, "mydog.stats", this::showStats);
            case "buraya" -> withDogs(sender, args, "mydog.comehere", this::comeHere);
            case "otur" -> withDogs(sender, args, "mydog.sit", (player, dogs) -> setSitting(sender, dogs, true));
            case "kalk" -> withDogs(sender, args, "mydog.sit", (player, dogs) -> setSitting(sender, dogs, false));
            case "saldır" -> withDogs(sender, args, "mydog.togglemode", (player, dogs) -> setAttackMode(sender, dogs, true));
            case "savun" -> withDogs(sender, args, "mydog.togglemode", (player, dogs) -> setAttackMode(sender, dogs, false));
            case "adlandır" -> rename(sender, args);
            case "kimlik" -> setIdentifier(sender, args);
            case "seviye" -> setLevel(sender, args);
            case "takas" -> trade(sender, args);
            case "kabul" -> acceptTrade(sender);
            case "reddet" -> denyTrade(sender);
            default -> error(sender, "Bilinmeyen komut. Komutlar için /köpek yardım yaz.");
        }
        return true;
    }

    private void showOverview(CommandSender sender) {
        sender.sendMessage(Component.text("---------------- " + plugin.getPluginMeta().getDisplayName() + " ----------------", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("Yazarlar: HeroGamers, siberanka", NamedTextColor.AQUA));
        if (sender instanceof Player player) {
            sender.sendMessage(Component.text("Kayıtlı köpek sayın: ", NamedTextColor.AQUA)
                    .append(Component.text(MyDog.getDogManager().dogsOwned(player), NamedTextColor.WHITE)));
        }
        sender.sendMessage(MessageUtils.legacy("&bKomutlar: &f/köpek yardım"));
    }

    private void showHelp(CommandSender sender) {
        sender.sendMessage(Component.text("---------------- MyDog komutları ----------------", NamedTextColor.YELLOW));
        help(sender, "mydog.help", "/köpek yardım", "Bu listeyi gösterir.");
        help(sender, "mydog.dogs", "/köpek liste", "Köpeklerini listeler.");
        help(sender, "mydog.stats", "/köpek durum <kimlik>", "Köpek bilgilerini gösterir.");
        help(sender, "mydog.comehere", "/köpek buraya <kimlik|tümü>", "Köpeklerini yanına çağırır.");
        help(sender, "mydog.sit", "/köpek otur|kalk <kimlik|tümü>", "Köpeklerinin duruşunu değiştirir.");
        help(sender, "mydog.togglemode", "/köpek saldır|savun <kimlik|tümü>", "Davranış kipini değiştirir.");
        help(sender, "mydog.rename", "/köpek adlandır <kimlik> <ad>", "Köpeğini adlandırır.");
        help(sender, "mydog.setid", "/köpek kimlik <kimlik> <yeni-kimlik>", "Liste kimliğini değiştirir.");
        help(sender, "mydog.putdown", "/köpek uyut <kimlik>", "Köpeğini öldürür ve kaydını siler.");
        help(sender, "mydog.free", "/köpek özgür <kimlik>", "Köpeğini sahipsiz bırakır.");
        help(sender, "mydog.trade", "/köpek takas <kimlik> <oyuncu> [fiyat]", "Takas isteği yollar.");
        help(sender, "mydog.trade", "/köpek kabul | /köpek reddet", "Bekleyen takası yanıtlar.");
        help(sender, "mydog.editlevel", "/köpek seviye <kimlik> <seviye>", "Köpek seviyesini ayarlar.");
        help(sender, "mydog.update", "/köpek güncelleme", "GitHub Releases üzerinden sürümü denetler.");
        help(sender, "mydog.reload", "/köpek yenile", "Yapılandırmayı yeniler.");
        help(sender, "mydog.save", "/köpek kaydet", "Yapılandırmayı ve köpekleri kaydeder.");
    }

    private void help(CommandSender sender, String permission, String usage, String description) {
        if (sender.hasPermission(permission)) {
            sender.sendMessage(Component.text(usage, NamedTextColor.AQUA)
                    .append(Component.text(" — " + description, NamedTextColor.WHITE)));
        }
    }

    private void reload(CommandSender sender) {
        if (!requirePermission(sender, "mydog.reload")) return;
        plugin.reloadSettings();
        plugin.restartUpdateChecker();
        success(sender, "Yapılandırma yeniden yüklendi.");
    }

    private void save(CommandSender sender) {
        if (!requirePermission(sender, "mydog.save")) return;
        plugin.saveSettings();
        success(sender, "Yapılandırma ve köpek verileri kaydedildi.");
    }

    private void checkUpdate(CommandSender sender) {
        if (!requirePermission(sender, "mydog.update")) return;
        if (!plugin.isUpdateCheckEnabled() || plugin.getUpdateChecker() == null) {
            error(sender, "Güncelleme denetimi yapılandırmada kapalı.");
            return;
        }
        success(sender, "GitHub Releases denetleniyor...");
        plugin.getUpdateChecker().checkNow().thenAccept(result -> {
            if (!plugin.isEnabled()) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> sendUpdateResult(sender, result));
        });
    }

    private void sendUpdateResult(CommandSender sender, UpdateChecker.Result result) {
        if (result.updateAvailable()) {
            sender.sendMessage(Component.text("[MyDog] Yeni sürüm: " + result.latestVersion()
                    + " — " + UpdateChecker.RELEASES_URI, NamedTextColor.GOLD));
        } else if (result.failed()) {
            error(sender, "Güncelleme denetlenemedi. Ayrıntı için konsolu incele.");
        } else {
            success(sender, "Kullandığın sürüm güncel.");
        }
    }

    private void listDogs(Player player, CommandSender sender) {
        List<Dog> dogs = sortedDogs(player);
        sender.sendMessage(Component.text("---------------- Köpeklerin ----------------", NamedTextColor.YELLOW));
        if (dogs.isEmpty()) {
            sender.sendMessage(Component.text("Listende köpek yok.", NamedTextColor.GRAY));
            return;
        }
        DecimalFormat decimal = new DecimalFormat("0.#");
        for (Dog dog : dogs) {
            Wolf wolf = dog.getWolf();
            Component health = Component.empty();
            if (wolf != null) {
                AttributeInstance maximum = wolf.getAttribute(RegistryUtils.maxHealth());
                double maxHealth = maximum == null ? wolf.getHealth() : maximum.getValue();
                health = Component.text(" (Can: " + decimal.format(wolf.getHealth()) + "/" + decimal.format(maxHealth) + ")", NamedTextColor.BLUE);
            }
            sender.sendMessage(Component.text("#" + dog.getIdentifier(), NamedTextColor.AQUA)
                    .append(Component.text(" — ", NamedTextColor.WHITE))
                    .append(Component.text(dog.getDogName(), dog.getDogColor()))
                    .append(health));
        }
    }

    private void putDown(Player player, Dog dog) {
        Wolf wolf = dog.getWolf();
        if (wolf == null) {
            error(player, "Köpek yüklü değil; güvenli biçimde uyutulamadı.");
            return;
        }
        success(player, "Üzgünüm dostum...");
        wolf.setHealth(0.0D);
    }

    private void release(Player player, Dog dog) {
        Wolf wolf = dog.getWolf();
        if (wolf != null) {
            wolf.customName(null);
            wolf.setCustomNameVisible(false);
            wolf.setSitting(false);
            wolf.setTamed(false);
        }
        MyDog.getDogManager().removeDog(dog.getDogId());
        success(player, dog.getDogName() + " özgür bırakıldı ve listeden silindi.");
    }

    private void setSitting(CommandSender sender, List<Dog> dogs, boolean sitting) {
        int changed = 0;
        for (Dog dog : dogs) {
            if (dog.getWolf() != null) {
                dog.sit(sitting);
                changed++;
            }
        }
        success(sender, changed + " köpek " + (sitting ? "oturdu." : "ayağa kalktı."));
    }

    private void setAttackMode(CommandSender sender, List<Dog> dogs, boolean attacking) {
        for (Dog dog : dogs) dog.setAngryMode(attacking);
        success(sender, dogs.size() + " köpek " + (attacking ? "saldırı" : "savunma") + " kipine geçti.");
    }

    private void showStats(Player player, Dog dog) {
        DecimalFormat decimal = new DecimalFormat("0.#");
        player.sendMessage(Component.text("---------------- " + dog.getDogName() + " ----------------", NamedTextColor.YELLOW));
        player.sendMessage(MessageUtils.legacy("&bKimlik: &f" + dog.getIdentifier()));
        player.sendMessage(MessageUtils.legacy("&bSeviye: &f" + dog.getLevel()));
        player.sendMessage(MessageUtils.legacy("&bDeneyim: &f" + dog.getExperience()));
        Wolf wolf = dog.getWolf();
        if (wolf != null) {
            AttributeInstance maximum = wolf.getAttribute(RegistryUtils.maxHealth());
            AttributeInstance damage = wolf.getAttribute(RegistryUtils.attackDamage());
            player.sendMessage(MessageUtils.legacy("&bCan: &f" + decimal.format(wolf.getHealth()) + "/"
                    + decimal.format(maximum == null ? wolf.getHealth() : maximum.getValue())));
            player.sendMessage(MessageUtils.legacy("&bHasar: &f" + decimal.format(damage == null ? 0.0D : damage.getValue())));
        }
        Location location = dog.getDogLocation();
        if (location != null) {
            String world = location.getWorld() == null ? "bilinmeyen dünya" : location.getWorld().getName();
            player.sendMessage(MessageUtils.legacy("&bSon konum: &f" + world + " "
                    + decimal.format(location.getX()) + ", " + decimal.format(location.getY()) + ", " + decimal.format(location.getZ())));
        }
    }

    private void comeHere(Player player, List<Dog> dogs) {
        int teleported = 0;
        for (Dog dog : dogs) {
            Wolf wolf = dog.getWolf();
            if (wolf == null) {
                Location lastLocation = dog.getDogLocation();
                if (lastLocation == null || lastLocation.getWorld() == null) continue;
                lastLocation.getChunk().load(false);
                wolf = dog.getWolf();
            }
            if (wolf != null && MyDog.getTeleportationManager().teleportDogToOwner(dog, player)) teleported++;
        }
        if (teleported == 0) error(player, "Çağrılabilecek yüklü bir köpek bulunamadı.");
        else success(player, teleported + " köpek yanına geldi.");
    }

    private void rename(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.rename", player -> {
            if (args.length < 3) {
                error(sender, "Kullanım: /köpek adlandır <kimlik> <ad>");
                return;
            }
            Dog dog = findDog(player, args[1]);
            if (dog == null) return;
            String name = String.join(" ", List.of(args).subList(2, args.length)).trim();
            if (!dog.setDogName(name)) {
                error(sender, "Ad 1-16 karakter olmalı ve kontrol karakteri içermemeli.");
                return;
            }
            sender.sendMessage(PREFIX.append(Component.text("Köpeğin yeni adı: ", NamedTextColor.GREEN))
                    .append(Component.text(dog.getDogName(), dog.getDogColor())));
        });
    }

    private void setIdentifier(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.setid", player -> {
            if (args.length != 3) {
                error(sender, "Kullanım: /köpek kimlik <kimlik> <yeni-kimlik>");
                return;
            }
            Dog dog = findDog(player, args[1]);
            Integer identifier = positiveInteger(args[2]);
            if (dog == null || identifier == null) {
                if (identifier == null) error(sender, "Yeni kimlik pozitif bir tam sayı olmalı.");
                return;
            }
            if (!MyDog.getDogManager().setNewId(dog, identifier)) error(sender, "Kimlik değiştirilemedi.");
            else success(sender, "Köpek kimliği " + identifier + " olarak değiştirildi.");
        });
    }

    private void setLevel(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.editlevel", player -> {
            if (args.length != 3) {
                error(sender, "Kullanım: /köpek seviye <kimlik> <seviye>");
                return;
            }
            Dog dog = findDog(player, args[1]);
            Integer level = positiveInteger(args[2]);
            if (dog == null || level == null) {
                if (level == null) error(sender, "Seviye pozitif bir tam sayı olmalı.");
                return;
            }
            Map<Integer, Level> levels = plugin.dogLevels;
            if (!levels.containsKey(level)) {
                error(sender, "Yapılandırmada bu seviye tanımlı değil.");
                return;
            }
            dog.setLevel(level);
            dog.updateWolf();
            MyDog.getDogManager().save();
            success(sender, "Köpeğin seviyesi " + level + " olarak ayarlandı.");
        });
    }

    private void trade(CommandSender sender, String[] args) {
        withPlayer(sender, "mydog.trade", seller -> {
            if (args.length < 3 || args.length > 4) {
                error(sender, "Kullanım: /köpek takas <kimlik> <oyuncu> [fiyat]");
                return;
            }
            Dog dog = findDog(seller, args[1]);
            Player receiver = plugin.getServer().getPlayerExact(args[2]);
            if (dog == null) return;
            if (receiver == null || receiver.equals(seller)) {
                error(sender, "Geçerli ve farklı bir çevrimiçi oyuncu seçmelisin.");
                return;
            }
            double price = 0.0D;
            if (args.length == 4) {
                try {
                    price = Double.parseDouble(args[3]);
                } catch (NumberFormatException ignored) {
                    error(sender, "Fiyat geçerli bir sayı olmalı.");
                    return;
                }
            }
            if (!Double.isFinite(price) || price < 0.0D || price > MAX_TRADE_PRICE) {
                error(sender, "Fiyat 0 ile " + MAX_TRADE_PRICE + " arasında sonlu bir sayı olmalı.");
                return;
            }
            if (!receiver.hasPermission("mydog.trade") || !MyDog.getDogManager().canTameMoreDogs(receiver)) {
                error(sender, "Alıcı takas yapamıyor veya köpek sınırına ulaşmış.");
                return;
            }
            if (price > 0.0D && MyDog.getEconomy() == null) {
                error(sender, "Ücretli takas için Vault ekonomi sağlayıcısı gerekli.");
                return;
            }
            if (!MyDog.getDogManager().handleNewTrade(dog, receiver, price)) {
                error(sender, "Alıcının zaten bekleyen takası var veya istek oluşturulamadı.");
                return;
            }
            receiver.sendMessage(Component.text(seller.getName() + ", " + dog.getDogName()
                            + " için " + (price == 0.0D ? "ücretsiz" : price + " para") + " takas önerdi. ", NamedTextColor.GOLD)
                    .append(Component.text("/köpek kabul", NamedTextColor.AQUA))
                    .append(Component.text(" veya ", NamedTextColor.GOLD))
                    .append(Component.text("/köpek reddet", NamedTextColor.AQUA)));
            success(sender, "Takas isteği gönderildi; 30 saniye geçerlidir.");
        });
    }

    private void acceptTrade(CommandSender sender) {
        withPlayer(sender, "mydog.trade", receiver -> {
            UUID sellerId = MyDog.getDogManager().getTradeSeller(receiver.getUniqueId());
            if (sellerId == null) {
                error(sender, "Bekleyen veya süresi geçmemiş bir takas yok.");
                return;
            }
            if (!MyDog.getDogManager().acceptTrade(receiver)) {
                error(sender, "Takas tamamlanamadı; bakiye, sahiplik ve çevrimiçi durumu kontrol et.");
                return;
            }
            success(sender, "Takas tamamlandı.");
            Player seller = plugin.getServer().getPlayer(sellerId);
            if (seller != null) success(seller, receiver.getName() + " takas isteğini kabul etti.");
        });
    }

    private void denyTrade(CommandSender sender) {
        withPlayer(sender, "mydog.trade", receiver -> {
            UUID sellerId = MyDog.getDogManager().getTradeSeller(receiver.getUniqueId());
            if (!MyDog.getDogManager().denyTrade(receiver)) {
                error(sender, "Bekleyen veya süresi geçmemiş bir takas yok.");
                return;
            }
            success(sender, "Takas reddedildi.");
            Player seller = sellerId == null ? null : plugin.getServer().getPlayer(sellerId);
            if (seller != null) success(seller, receiver.getName() + " takas isteğini reddetti.");
        });
    }

    private void withDog(CommandSender sender, String[] args, String permission, DogAction action) {
        withPlayer(sender, permission, player -> {
            if (args.length != 2) {
                error(sender, "Bu komut için bir köpek kimliği gerekli.");
                return;
            }
            Dog dog = findDog(player, args[1]);
            if (dog != null) action.run(player, dog);
        });
    }

    private void withDogs(CommandSender sender, String[] args, String permission, DogsAction action) {
        withPlayer(sender, permission, player -> {
            if (args.length != 2) {
                error(sender, "Bir köpek kimliği veya 'tümü' gerekli.");
                return;
            }
            List<Dog> dogs;
            if (normalize(args[1]).equals("tümü")) {
                dogs = sortedDogs(player);
            } else {
                Dog dog = findDog(player, args[1]);
                if (dog == null) return;
                dogs = List.of(dog);
            }
            if (dogs.isEmpty()) error(sender, "Listende köpek yok.");
            else action.run(player, dogs);
        });
    }

    private void withPlayer(CommandSender sender, String permission, PlayerAction action) {
        if (!(sender instanceof Player player)) {
            error(sender, "Bu komut yalnızca oyuncular tarafından kullanılabilir.");
            return;
        }
        if (!requirePermission(sender, permission)) return;
        action.run(player);
    }

    private Dog findDog(Player player, String value) {
        Integer identifier = positiveInteger(value);
        if (identifier == null) {
            error(player, "Köpek kimliği pozitif bir tam sayı olmalı. /köpek liste");
            return null;
        }
        Dog dog = MyDog.getDogManager().getDog(identifier, player.getUniqueId());
        if (dog == null) error(player, "Bu kimliğe sahip bir köpeğin yok. /köpek liste");
        return dog;
    }

    private List<Dog> sortedDogs(Player player) {
        List<Dog> dogs = new ArrayList<>(MyDog.getDogManager().getDogs(player.getUniqueId()));
        dogs.sort(Comparator.comparingInt(Dog::getIdentifier));
        return dogs;
    }

    private boolean requirePermission(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) return true;
        error(sender, "Bu komut için yetkin yok.");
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

    private static String normalize(String value) {
        return value.toLowerCase(TURKISH);
    }

    private static void success(CommandSender sender, String message) {
        sender.sendMessage(PREFIX.append(Component.text(message, NamedTextColor.GREEN)));
    }

    private static void error(CommandSender sender, String message) {
        sender.sendMessage(PREFIX.append(Component.text(message, NamedTextColor.RED)));
    }

    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equals("köpek") || args.length == 0) return Collections.emptyList();
        List<String> candidates = new ArrayList<>();
        if (args.length == 1) {
            addIfPermitted(sender, candidates, "mydog.help", "yardım");
            addIfPermitted(sender, candidates, "mydog.dogs", "liste", "köpekler");
            addIfPermitted(sender, candidates, "mydog.stats", "durum", "istatistik");
            addIfPermitted(sender, candidates, "mydog.comehere", "buraya");
            addIfPermitted(sender, candidates, "mydog.sit", "otur", "kalk");
            addIfPermitted(sender, candidates, "mydog.togglemode", "saldır", "savun");
            addIfPermitted(sender, candidates, "mydog.rename", "adlandır");
            addIfPermitted(sender, candidates, "mydog.setid", "kimlik");
            addIfPermitted(sender, candidates, "mydog.putdown", "uyut");
            addIfPermitted(sender, candidates, "mydog.free", "özgür");
            addIfPermitted(sender, candidates, "mydog.trade", "takas", "kabul", "reddet");
            addIfPermitted(sender, candidates, "mydog.editlevel", "seviye");
            addIfPermitted(sender, candidates, "mydog.update", "güncelleme");
            addIfPermitted(sender, candidates, "mydog.reload", "yenile");
            addIfPermitted(sender, candidates, "mydog.save", "kaydet");
        } else if (sender instanceof Player player && args.length == 2) {
            String subCommand = normalize(args[0]);
            if (List.of("durum", "istatistik", "buraya", "otur", "kalk", "saldır", "savun", "adlandır", "kimlik", "uyut", "özgür", "seviye", "takas").contains(subCommand)) {
                for (Dog dog : sortedDogs(player)) candidates.add(Integer.toString(dog.getIdentifier()));
                if (List.of("buraya", "otur", "kalk", "saldır", "savun").contains(subCommand)) candidates.add("tümü");
            }
        } else if (args.length == 3 && normalize(args[0]).equals("takas")) {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                if (!player.equals(sender)) candidates.add(player.getName());
            }
        }
        List<String> completions = new ArrayList<>();
        StringUtil.copyPartialMatches(args[args.length - 1], candidates, completions);
        Collections.sort(completions);
        return completions;
    }

    private static void addIfPermitted(CommandSender sender, List<String> target, String permission, String... values) {
        if (sender.hasPermission(permission)) Collections.addAll(target, values);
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
}
