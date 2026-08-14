package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class CommandSettings {
    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");
    private static final Pattern VALID_LABEL = Pattern.compile("[\\p{L}\\p{N}_-]{1,32}");
    private static final Map<Action, List<String>> DEFAULTS = defaults();

    private final String main;
    private final List<String> aliases;
    private final Map<Action, List<String>> labels;
    private final Map<String, Action> lookup;

    private CommandSettings(String main, List<String> aliases, Map<Action, List<String>> labels) {
        this.main = main;
        this.aliases = List.copyOf(aliases);
        this.labels = Collections.unmodifiableMap(new EnumMap<>(labels));
        Map<String, Action> actions = new LinkedHashMap<>();
        labels.forEach((action, values) -> values.forEach(value -> actions.put(value, action)));
        this.lookup = Map.copyOf(actions);
    }

    static CommandSettings defaultsOnly() {
        return new CommandSettings("köpek", List.of(), DEFAULTS);
    }

    static CommandSettings load(FileConfiguration config, Consumer<String> warning) {
        String main = validOrDefault(config.getString("Commands.Main"), "köpek", warning, "ana komut");
        List<String> aliases = sanitize(config.getStringList("Commands.Aliases"), Set.of(main), warning,
                "ana komut takma adı");

        Set<String> used = new LinkedHashSet<>();
        Map<Action, List<String>> labels = new EnumMap<>(Action.class);
        for (Action action : Action.values()) {
            String path = "Commands.Subcommands." + action.configKey;
            List<String> configured = config.isList(path) ? config.getStringList(path) : DEFAULTS.get(action);
            List<String> sanitized = sanitize(configured, used, warning, action.configKey + " alt komutu");
            if (sanitized.isEmpty()) {
                sanitized = sanitize(DEFAULTS.get(action), used, warning, action.configKey + " varsayılanı");
            }
            labels.put(action, sanitized);
            used.addAll(sanitized);
        }
        return new CommandSettings(main, aliases, labels);
    }

    void write(FileConfiguration config) {
        config.set("Commands.Main", main);
        config.set("Commands.Aliases", aliases);
        labels.forEach((action, values) -> config.set("Commands.Subcommands." + action.configKey, values));
    }

    String main() {
        return main;
    }

    List<String> aliases() {
        return aliases;
    }

    Action action(String input) {
        return lookup.get(normalize(input));
    }

    List<String> labels(Action action) {
        return labels.get(action);
    }

    String primary(Action action) {
        return labels(action).getFirst();
    }

    private static String validOrDefault(String value, String fallback, Consumer<String> warning, String description) {
        if (value == null) return fallback;
        String normalized = normalize(value);
        if (VALID_LABEL.matcher(normalized).matches()) return normalized;
        warning.accept("Geçersiz " + description + " '" + value + "'; '" + fallback + "' kullanılıyor.");
        return fallback;
    }

    private static List<String> sanitize(List<String> values, Set<String> reserved, Consumer<String> warning,
                                         String description) {
        List<String> sanitized = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>(reserved);
        for (String value : values) {
            String normalized = normalize(value);
            if (!VALID_LABEL.matcher(normalized).matches()) {
                warning.accept("Geçersiz " + description + " atlandı: '" + value + "'.");
            } else if (!seen.add(normalized)) {
                warning.accept("Yinelenen " + description + " atlandı: '" + normalized + "'.");
            } else {
                sanitized.add(normalized);
            }
        }
        return List.copyOf(sanitized);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(TURKISH);
    }

    private static Map<Action, List<String>> defaults() {
        Map<Action, List<String>> values = new EnumMap<>(Action.class);
        values.put(Action.HELP, List.of("yardım"));
        values.put(Action.DOGS, List.of("liste", "köpekler"));
        values.put(Action.STATS, List.of("durum", "istatistik"));
        values.put(Action.HEAL, List.of("iyileştir"));
        values.put(Action.COME_HERE, List.of("çağır"));
        values.put(Action.ATTACK, List.of("saldır"));
        values.put(Action.DEFENCE, List.of("savun"));
        values.put(Action.CALM, List.of("sakinleştir"));
        values.put(Action.SIT, List.of("otur"));
        values.put(Action.STAND, List.of("kalk"));
        values.put(Action.RENAME, List.of("adlandır"));
        values.put(Action.FREE, List.of("özgür"));
        values.put(Action.PUT_DOWN, List.of("uyut"));
        values.put(Action.SET_ID, List.of("kimlik"));
        values.put(Action.SET_LEVEL, List.of("seviye"));
        values.put(Action.TRADE, List.of("takas"));
        values.put(Action.ACCEPT, List.of("kabul"));
        values.put(Action.DENY, List.of("reddet"));
        values.put(Action.RELOAD, List.of("yenile"));
        values.put(Action.SAVE, List.of("kaydet"));
        values.put(Action.UPDATE, List.of("güncelleme"));
        return Map.copyOf(values);
    }

    enum Action {
        HELP("Help"), DOGS("Dogs"), STATS("Stats"), HEAL("Heal"), COME_HERE("ComeHere"), ATTACK("Attack"),
        DEFENCE("Defence"), CALM("Calm"), SIT("Sit"), STAND("Stand"), RENAME("Rename"), FREE("Free"),
        PUT_DOWN("PutDown"), SET_ID("SetId"), SET_LEVEL("SetLevel"), TRADE("Trade"),
        ACCEPT("Accept"), DENY("Deny"), RELOAD("Reload"), SAVE("Save"), UPDATE("Update");

        private final String configKey;

        Action(String configKey) {
            this.configKey = configKey;
        }
    }
}
