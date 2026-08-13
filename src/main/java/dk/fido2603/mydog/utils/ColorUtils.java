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

    public static DyeColor randomDyeColor() {
        return DyeColor.values()[RANDOM.nextInt(DyeColor.values().length)];
    }
}
