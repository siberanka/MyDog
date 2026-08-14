package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Objects;

/** Validates the client-side owner-team nametag inheritance compatibility switch. */
public record OwnerNametagInheritanceSettings(boolean enabled, boolean applyToAllTamedPets) {
    public static final String ROOT = "Compatibility.OwnerNametagInheritanceFix";
    public static final String PATH = ROOT + ".Enabled";
    public static final String ALL_PETS_PATH = ROOT + ".ApplyToAllTamedPets";
    public static final OwnerNametagInheritanceSettings DEFAULTS =
            new OwnerNametagInheritanceSettings(true, false);

    public static Result load(FileConfiguration config) {
        Objects.requireNonNull(config, "config");
        Object suppliedEnabled = config.get(PATH);
        Object suppliedAllPets = config.get(ALL_PETS_PATH);
        boolean repaired = !(suppliedEnabled instanceof Boolean)
                || !(suppliedAllPets instanceof Boolean);
        boolean enabled = suppliedEnabled instanceof Boolean value ? value : DEFAULTS.enabled;
        boolean allPets = suppliedAllPets instanceof Boolean value ? value : DEFAULTS.applyToAllTamedPets;
        return new Result(new OwnerNametagInheritanceSettings(enabled, allPets), repaired);
    }

    public void write(FileConfiguration config) {
        Objects.requireNonNull(config, "config");
        config.set(PATH, enabled);
        config.set(ALL_PETS_PATH, applyToAllTamedPets);
        config.setComments(ROOT, List.of(
                "TAB veya UnlimitedNameTags oyuncunun Vanilla etiketini takım üzerinden gizlediğinde",
                "Minecraft 1.9+ bu görünürlüğü evcil hayvana da aktarır. Bu seçenek yalnızca MyDog",
                "kurtlarının istemciye gönderilen sahip metadata alanını PacketEvents ile ayırır.",
                "Sunucudaki gerçek sahiplik, takım/PvP kuralları ve kurt davranışı değiştirilmez.",
                "PacketEvents yoksa MyDog çalışmaya devam eder; bu uyumluluk düzeltmesi uygulanmaz."
        ));
        config.setComments(ALL_PETS_PATH, List.of(
                "Varsayılan false: yalnızca MyDog kayıtlı kurtları etkilenir.",
                "true olduğunda sahip metadata alanı bulunan bütün evcilleştirilmiş Bukkit petleri kapsanır.",
                "Sahipsiz moblar ve bu metadata alanını kullanmayan özel moblar değiştirilmez."
        ));
    }

    public record Result(OwnerNametagInheritanceSettings settings, boolean repaired) {
    }
}
