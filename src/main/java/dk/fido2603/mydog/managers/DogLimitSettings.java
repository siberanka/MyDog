package dk.fido2603.mydog.managers;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.function.Predicate;

/** Resolves a deterministic maximum dog count from configured group permission nodes. */
public final class DogLimitSettings {
    public static final String DEFAULT_PATH = "DogSettings.Limits.Default";
    public static final String GROUPS_PATH = "DogSettings.Limits.Groups";
    public static final String BYPASS_PERMISSION = "mydog.limit.bypass";
    private static final String GROUP_PERMISSION_PREFIX = "mydog.limit.";
    private static final int MAX_GROUPS = 128;
    private static final int MAX_DOGS = 10_000;
    private static final Pattern GROUP_NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");

    private final int defaultLimit;
    private final Map<String, Integer> groupLimits;

    private DogLimitSettings(int defaultLimit, Map<String, Integer> groupLimits) {
        this.defaultLimit = defaultLimit;
        this.groupLimits = Map.copyOf(groupLimits);
    }

    public static DogLimitSettings unlimited() {
        return new DogLimitSettings(-1, Map.of());
    }

    public static Result load(FileConfiguration config) {
        boolean repaired = false;
        Integer configuredDefault = exactInteger(config.get(DEFAULT_PATH));
        int defaultLimit;
        if (configuredDefault == null && config.get(DEFAULT_PATH) != null) {
            defaultLimit = -1;
            repaired = true;
        } else {
            defaultLimit = configuredDefault == null ? -1 : configuredDefault;
            if (!validLimit(defaultLimit)) {
                defaultLimit = -1;
                repaired = true;
            }
        }

        Map<String, Integer> groups = new LinkedHashMap<>();
        Object rawGroups = config.get(GROUPS_PATH);
        if (rawGroups != null && !(rawGroups instanceof ConfigurationSection) && !(rawGroups instanceof Map<?, ?>)) {
            repaired = true;
        }
        ConfigurationSection section = config.getConfigurationSection(GROUPS_PATH);
        if (section != null) {
            int examined = 0;
            if (section.getKeys(false).size() > MAX_GROUPS) repaired = true;
            for (String rawName : section.getKeys(false)) {
                if (examined++ >= MAX_GROUPS) break;
                String name = rawName.toLowerCase(Locale.ROOT);
                Integer limit = exactInteger(section.get(rawName));
                if (!GROUP_NAME.matcher(name).matches() || limit == null || !validLimit(limit)
                        || groups.putIfAbsent(name, limit) != null) {
                    repaired = true;
                    continue;
                }
                if (!rawName.equals(name)) repaired = true;
            }
        } else if (rawGroups instanceof Map<?, ?> configuredGroups) {
            int examined = 0;
            if (configuredGroups.size() > MAX_GROUPS) repaired = true;
            for (Map.Entry<?, ?> entry : configuredGroups.entrySet()) {
                if (examined++ >= MAX_GROUPS) break;
                String rawName = entry.getKey() instanceof String value ? value : null;
                String name = rawName == null ? "" : rawName.toLowerCase(Locale.ROOT);
                Integer limit = exactInteger(entry.getValue());
                if (!GROUP_NAME.matcher(name).matches() || limit == null || !validLimit(limit)
                        || groups.putIfAbsent(name, limit) != null) {
                    repaired = true;
                    continue;
                }
                if (!rawName.equals(name)) repaired = true;
            }
        }
        return new Result(new DogLimitSettings(defaultLimit, groups), repaired);
    }

    /** -1 means unlimited. When several groups match, the largest finite allowance wins. */
    public int limitFor(Player player) {
        if (player == null) return 0;
        return limitFor(player::hasPermission);
    }

    int limitFor(Predicate<String> permissions) {
        if (permissions.test(BYPASS_PERMISSION)) return -1;
        Integer matched = null;
        for (Map.Entry<String, Integer> group : groupLimits.entrySet()) {
            if (!permissions.test(GROUP_PERMISSION_PREFIX + group.getKey())) continue;
            int candidate = group.getValue();
            if (candidate == -1) return -1;
            if (matched == null || candidate > matched) matched = candidate;
        }
        return matched == null ? defaultLimit : matched;
    }

    public void write(FileConfiguration config) {
        config.set(DEFAULT_PATH, defaultLimit);
        config.setComments(DEFAULT_PATH, List.of(
                "Hiçbir limit grubu eşleşmeyen oyuncunun azami kayıtlı köpek sayısı.",
                "-1 sınırsızdır; 0 yeni köpek edinmeyi kapatır; izin verilen aralık -1..10000."
        ));
        config.set(GROUPS_PATH, new LinkedHashMap<>(groupLimits));
        config.setComments(GROUPS_PATH, List.of(
                "Her anahtar mydog.limit.<grup> permission node'unu oluşturur. Örnek: vip: 10",
                "Birden fazla grup eşleşirse en yüksek limit kullanılır; gruptaki -1 sınırsızdır.",
                "mydog.limit.bypass her zaman bütün sınırlardan muaftır. En çok 128 grup okunur."
        ));
    }

    private static boolean validLimit(int value) {
        return value >= -1 && value <= MAX_DOGS;
    }

    private static Integer exactInteger(Object value) {
        if (!(value instanceof Number number)) return null;
        double asDouble = number.doubleValue();
        long asLong = number.longValue();
        if (!Double.isFinite(asDouble) || Double.compare(asDouble, asLong) != 0
                || asLong < Integer.MIN_VALUE || asLong > Integer.MAX_VALUE) return null;
        return (int) asLong;
    }

    public record Result(DogLimitSettings settings, boolean repaired) {
    }
}
