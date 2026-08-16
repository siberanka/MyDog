package dk.fido2603.mydog.managers;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Immutable, dependency-free teleport restrictions loaded from config.yml. */
public final class TeleportPolicy {
    public static final String WORLDS_PATH = "Settings.Teleportation.BlockedWorlds";
    public static final String REGIONS_PATH = "Settings.Teleportation.BlockedRegions";
    private static final int MAX_WORLDS = 128;
    private static final int MAX_REGIONS = 128;
    private static final int MAX_NAME_LENGTH = 128;
    private static final int MIN_COORDINATE = -30_000_000;
    private static final int MAX_COORDINATE = 30_000_000;
    private static final int MIN_Y = -2_048;
    private static final int MAX_Y = 2_048;

    private final List<String> worldNames;
    private final Set<String> normalizedWorlds;
    private final Map<String, Region> regions;

    private TeleportPolicy(List<String> worldNames, Map<String, Region> regions) {
        this.worldNames = List.copyOf(worldNames);
        this.normalizedWorlds = worldNames.stream()
                .map(name -> name.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.regions = Map.copyOf(regions);
    }

    public static TeleportPolicy allowAll() {
        return new TeleportPolicy(List.of(), Map.of());
    }

    public static Result load(FileConfiguration config) {
        boolean repaired = false;
        List<String> worlds = new ArrayList<>();
        Object rawWorlds = config.get(WORLDS_PATH);
        if (rawWorlds != null && !(rawWorlds instanceof List<?>)) {
            repaired = true;
        } else if (rawWorlds instanceof List<?> configuredWorlds) {
            Set<String> normalized = new LinkedHashSet<>();
            if (configuredWorlds.size() > MAX_WORLDS) repaired = true;
            int examined = 0;
            for (Object entry : configuredWorlds) {
                if (examined++ >= MAX_WORLDS) break;
                if (!(entry instanceof String value)) {
                    repaired = true;
                    continue;
                }
                String name = value.trim();
                String key = name.toLowerCase(Locale.ROOT);
                if (!validName(name) || !normalized.add(key)) {
                    repaired = true;
                    continue;
                }
                worlds.add(name);
                if (!value.equals(name)) repaired = true;
            }
        }

        Map<String, Region> regions = new LinkedHashMap<>();
        Object rawRegions = config.get(REGIONS_PATH);
        if (rawRegions != null && !(rawRegions instanceof ConfigurationSection) && !(rawRegions instanceof Map<?, ?>)) {
            repaired = true;
        }
        ConfigurationSection section = config.getConfigurationSection(REGIONS_PATH);
        if (section != null) {
            List<String> keys = new ArrayList<>(section.getKeys(false));
            if (keys.size() > MAX_REGIONS) repaired = true;
            int examined = 0;
            for (String key : keys) {
                if (examined++ >= MAX_REGIONS) break;
                ConfigurationSection region = section.getConfigurationSection(key);
                Region parsed = parseRegion(key, region);
                if (parsed == null || regions.putIfAbsent(key, parsed) != null) {
                    repaired = true;
                    continue;
                }
                if (!region.getKeys(false).equals(Set.of("World", "Min", "Max"))) repaired = true;
            }
        } else if (rawRegions instanceof Map<?, ?> configuredRegions) {
            if (configuredRegions.size() > MAX_REGIONS) repaired = true;
            int examined = 0;
            for (Map.Entry<?, ?> entry : configuredRegions.entrySet()) {
                if (examined++ >= MAX_REGIONS) break;
                String key = entry.getKey() instanceof String value ? value : null;
                Region parsed = entry.getValue() instanceof Map<?, ?> values ? parseRegion(key, values) : null;
                if (parsed == null || regions.putIfAbsent(key, parsed) != null) repaired = true;
                if (entry.getValue() instanceof Map<?, ?> values
                        && !values.keySet().equals(Set.of("World", "Min", "Max"))) repaired = true;
            }
        }
        return new Result(new TeleportPolicy(worlds, regions), repaired);
    }

    public boolean blocks(Location location) {
        if (location == null || location.getWorld() == null) return true;
        return blocks(location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    /** World-only prefilter for recovery before an entity's exact coordinates are known. */
    public boolean blocksWorld(String world) {
        return world == null || normalizedWorlds.contains(world.toLowerCase(Locale.ROOT));
    }

    boolean blocks(String world, int x, int y, int z) {
        if (world == null) return true;
        String normalized = world.toLowerCase(Locale.ROOT);
        if (normalizedWorlds.contains(normalized)) return true;
        for (Region region : regions.values()) {
            if (region.contains(normalized, x, y, z)) return true;
        }
        return false;
    }

    public void write(FileConfiguration config) {
        config.set(WORLDS_PATH, worldNames);
        config.setComments(WORLDS_PATH, List.of(
                "Köpeklerin ne içinden ne de içine ışınlanabileceği dünya adları.",
                "Karşılaştırma büyük/küçük harfe duyarsızdır. Örnek: [world_nether, etkinlik]"
        ));

        Map<String, Object> serialized = new LinkedHashMap<>();
        for (Map.Entry<String, Region> entry : regions.entrySet()) {
            Region region = entry.getValue();
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("World", region.worldName());
            values.put("Min", List.of(region.minX(), region.minY(), region.minZ()));
            values.put("Max", List.of(region.maxX(), region.maxY(), region.maxZ()));
            serialized.put(entry.getKey(), values);
        }
        config.set(REGIONS_PATH, serialized);
        config.setComments(REGIONS_PATH, List.of(
                "Köpeklerin ne içinden ne de içine ışınlanabileceği bağımsız küboid bölgeler.",
                "Örnek: spawn: {World: world, Min: [-100, -64, -100], Max: [100, 320, 100]}",
                "En çok 128 dünya ve 128 bölge okunur; geçersiz girdiler yedek alındıktan sonra kaldırılır."
        ));
    }

    private static Region parseRegion(String key, ConfigurationSection section) {
        if (!validName(key) || section == null) return null;
        String world = section.getString("World");
        List<?> minimum = section.getList("Min");
        List<?> maximum = section.getList("Max");
        if (!validName(world) || minimum == null || maximum == null || minimum.size() != 3 || maximum.size() != 3) {
            return null;
        }
        Integer minX = coordinate(minimum.get(0), MIN_COORDINATE, MAX_COORDINATE);
        Integer minY = coordinate(minimum.get(1), MIN_Y, MAX_Y);
        Integer minZ = coordinate(minimum.get(2), MIN_COORDINATE, MAX_COORDINATE);
        Integer maxX = coordinate(maximum.get(0), MIN_COORDINATE, MAX_COORDINATE);
        Integer maxY = coordinate(maximum.get(1), MIN_Y, MAX_Y);
        Integer maxZ = coordinate(maximum.get(2), MIN_COORDINATE, MAX_COORDINATE);
        if (minX == null || minY == null || minZ == null || maxX == null || maxY == null || maxZ == null) return null;
        return new Region(world, world.toLowerCase(Locale.ROOT),
                Math.min(minX, maxX), Math.min(minY, maxY), Math.min(minZ, maxZ),
                Math.max(minX, maxX), Math.max(minY, maxY), Math.max(minZ, maxZ));
    }

    private static Region parseRegion(String key, Map<?, ?> values) {
        if (!validName(key)) return null;
        Object rawWorld = values.get("World");
        Object rawMinimum = values.get("Min");
        Object rawMaximum = values.get("Max");
        if (!(rawWorld instanceof String world) || !(rawMinimum instanceof List<?> minimum)
                || !(rawMaximum instanceof List<?> maximum)) return null;
        return parseRegionValues(world, minimum, maximum);
    }

    private static Region parseRegionValues(String world, List<?> minimum, List<?> maximum) {
        if (!validName(world) || minimum.size() != 3 || maximum.size() != 3) return null;
        Integer minX = coordinate(minimum.get(0), MIN_COORDINATE, MAX_COORDINATE);
        Integer minY = coordinate(minimum.get(1), MIN_Y, MAX_Y);
        Integer minZ = coordinate(minimum.get(2), MIN_COORDINATE, MAX_COORDINATE);
        Integer maxX = coordinate(maximum.get(0), MIN_COORDINATE, MAX_COORDINATE);
        Integer maxY = coordinate(maximum.get(1), MIN_Y, MAX_Y);
        Integer maxZ = coordinate(maximum.get(2), MIN_COORDINATE, MAX_COORDINATE);
        if (minX == null || minY == null || minZ == null || maxX == null || maxY == null || maxZ == null) return null;
        return new Region(world, world.toLowerCase(Locale.ROOT),
                Math.min(minX, maxX), Math.min(minY, maxY), Math.min(minZ, maxZ),
                Math.max(minX, maxX), Math.max(minY, maxY), Math.max(minZ, maxZ));
    }

    private static Integer coordinate(Object value, int minimum, int maximum) {
        if (!(value instanceof Number number)) return null;
        double asDouble = number.doubleValue();
        long asLong = number.longValue();
        if (!Double.isFinite(asDouble) || Double.compare(asDouble, asLong) != 0 || asLong < minimum || asLong > maximum) {
            return null;
        }
        return (int) asLong;
    }

    private static boolean validName(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_NAME_LENGTH
                && value.codePoints().noneMatch(Character::isISOControl);
    }

    private record Region(String worldName, String normalizedWorld, int minX, int minY, int minZ,
                          int maxX, int maxY, int maxZ) {
        private boolean contains(String world, int x, int y, int z) {
            return normalizedWorld.equals(world) && x >= minX && x <= maxX && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }
    }

    public record Result(TeleportPolicy policy, boolean repaired) {
    }
}
