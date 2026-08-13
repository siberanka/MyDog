package dk.fido2603.mydog.utils;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.DyeColor;

import java.util.Random;

public final class ColorUtils {
    private static final Random RANDOM = new Random();

    private ColorUtils() {
    }

    public static NamedTextColor getTextColorFromDyeColor(DyeColor dyeColor) {
        return switch (dyeColor) {
            case BLACK, BROWN -> NamedTextColor.BLACK;
            case BLUE -> NamedTextColor.DARK_BLUE;
            case CYAN -> NamedTextColor.BLUE;
            case GRAY -> NamedTextColor.DARK_GRAY;
            case GREEN -> NamedTextColor.DARK_GREEN;
            case LIGHT_BLUE -> NamedTextColor.AQUA;
            case LIGHT_GRAY -> NamedTextColor.GRAY;
            case LIME -> NamedTextColor.GREEN;
            case MAGENTA -> NamedTextColor.LIGHT_PURPLE;
            case ORANGE -> NamedTextColor.GOLD;
            case PINK -> NamedTextColor.RED;
            case PURPLE -> NamedTextColor.DARK_PURPLE;
            case RED -> NamedTextColor.DARK_RED;
            case YELLOW -> NamedTextColor.YELLOW;
            case WHITE -> NamedTextColor.WHITE;
        };
    }

    public static String legacyCode(NamedTextColor color) {
        if (color == NamedTextColor.BLACK) return "&0";
        if (color == NamedTextColor.DARK_BLUE) return "&1";
        if (color == NamedTextColor.DARK_GREEN) return "&2";
        if (color == NamedTextColor.DARK_AQUA) return "&3";
        if (color == NamedTextColor.DARK_RED) return "&4";
        if (color == NamedTextColor.DARK_PURPLE) return "&5";
        if (color == NamedTextColor.GOLD) return "&6";
        if (color == NamedTextColor.GRAY) return "&7";
        if (color == NamedTextColor.DARK_GRAY) return "&8";
        if (color == NamedTextColor.BLUE) return "&9";
        if (color == NamedTextColor.GREEN) return "&a";
        if (color == NamedTextColor.AQUA) return "&b";
        if (color == NamedTextColor.RED) return "&c";
        if (color == NamedTextColor.LIGHT_PURPLE) return "&d";
        if (color == NamedTextColor.YELLOW) return "&e";
        return "&f";
    }

    public static DyeColor randomDyeColor() {
        return DyeColor.values()[RANDOM.nextInt(DyeColor.values().length)];
    }
}
