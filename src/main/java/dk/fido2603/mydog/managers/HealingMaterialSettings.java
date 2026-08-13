package dk.fido2603.mydog.managers;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Validates the ordered set of unmodified Vanilla wolf foods used by MyDog. */
public final class HealingMaterialSettings {
    public static final String CONFIG_PATH = "DogSettings.HealingMaterials";
    public static final double VANILLA_HEAL_POINTS = 2.0D;

    private static final List<Material> ALLOWED = List.of(
            Material.BEEF,
            Material.CHICKEN,
            Material.COOKED_BEEF,
            Material.COOKED_CHICKEN,
            Material.COOKED_MUTTON,
            Material.COOKED_PORKCHOP,
            Material.COOKED_RABBIT,
            Material.MUTTON,
            Material.PORKCHOP,
            Material.RABBIT,
            Material.ROTTEN_FLESH,
            Material.COD,
            Material.COOKED_COD,
            Material.SALMON,
            Material.COOKED_SALMON,
            Material.TROPICAL_FISH,
            Material.PUFFERFISH,
            Material.RABBIT_STEW
    );
    private static final Map<String, Material> BY_NAME;
    private static final Set<Material> ALLOWED_SET = Set.copyOf(ALLOWED);

    static {
        Map<String, Material> values = new LinkedHashMap<>();
        for (Material material : ALLOWED) values.put(material.name(), material);
        BY_NAME = Collections.unmodifiableMap(values);
    }

    private HealingMaterialSettings() {
    }

    public static List<Material> defaults() {
        return ALLOWED;
    }

    public static Result load(FileConfiguration config) {
        Object raw = config.get(CONFIG_PATH);
        if (raw == null) return new Result(ALLOWED, false);
        if (!(raw instanceof List<?> configured)) return new Result(List.of(), true);

        List<Material> materials = new ArrayList<>();
        Set<Material> seen = new LinkedHashSet<>();
        boolean repaired = configured.size() > ALLOWED.size();
        int examined = 0;
        for (Object entry : configured) {
            if (examined++ >= ALLOWED.size()) break;
            if (!(entry instanceof String value)) {
                repaired = true;
                continue;
            }
            Material material = BY_NAME.get(value.trim().toUpperCase(Locale.ROOT));
            if (material == null || !seen.add(material)) {
                repaired = true;
                continue;
            }
            materials.add(material);
            if (!value.equals(material.name())) repaired = true;
        }
        return new Result(materials, repaired);
    }

    public static void write(FileConfiguration config, List<Material> materials) {
        List<String> names = materials.stream().filter(ALLOWED_SET::contains).map(Material::name).distinct().toList();
        config.set(CONFIG_PATH, names);
        config.setComments(CONFIG_PATH, List.of(
                "Köpek iyileştirmesinde kullanılacak malzemeler öncelik sırasıyla yazılır.",
                "Komut, oyuncunun depolama envanterinde önce listedeki malzemeyi, sonra slot sırasını kullanır.",
                "Yalnızca özel isim/lore/PDC taşımayan normal eşyalar tüketilir; boş liste iyileştirmeyi kapatır.",
                "Her geçerli malzeme modern Vanilla kurt beslemesi gibi eşya başına 2 can iyileştirir.",
                "Eklenebilenler: " + String.join(", ", BY_NAME.keySet())
        ));
    }

    public static boolean isAllowed(Material material) {
        return ALLOWED_SET.contains(material);
    }

    public record Result(List<Material> materials, boolean repaired) {
        public Result {
            materials = List.copyOf(materials);
        }
    }
}
