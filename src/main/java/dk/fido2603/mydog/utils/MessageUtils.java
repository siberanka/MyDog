package dk.fido2603.mydog.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

public final class MessageUtils {
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.legacyAmpersand();
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private MessageUtils() {
    }

    public static Component legacy(String message) {
        return AMPERSAND.deserialize(message == null ? "" : message);
    }

    public static String plain(Component component) {
        return component == null ? "" : PLAIN.serialize(component);
    }

    public static String stripLegacy(String text) {
        return text == null ? "" : PLAIN.serialize(SECTION.deserialize(text));
    }
}
