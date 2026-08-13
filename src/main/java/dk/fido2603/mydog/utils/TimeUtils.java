package dk.fido2603.mydog.utils;

import java.util.concurrent.TimeUnit;

public class TimeUtils {
    private TimeUtils() {
        throw new IllegalStateException("Utility class");
    }

    // From my other plugin, Semi-Hardcore
    public static String parseMillisToUFString(long millis) {
        long days = TimeUnit.MILLISECONDS.toDays(millis);
        long hours = TimeUnit.MILLISECONDS.toHours(millis);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(millis);
        String d = "gün";
        String h = "saat";
        String m = "dakika";

        if (days > 0) {
            if ((hours - TimeUnit.DAYS.toHours(days)) > 0) {
                if ((minutes - TimeUnit.HOURS.toMinutes(hours)) > 0) {
                    return String.format("%d %s, %d %s ve %d %s", days, d, hours - TimeUnit.DAYS.toHours(days), h, minutes - TimeUnit.HOURS.toMinutes(hours), m);
                }
                // Send the return string
                return String.format("%d %s, %d %s", days, d, hours - TimeUnit.DAYS.toHours(days), h);
            }
            // Send the return string
            return String.format("%d %s", days, d);
        }
        if (hours > 0) {
            if ((minutes - TimeUnit.HOURS.toMinutes(hours)) > 0) {
                return String.format("%d %s ve %d %s", hours, h, minutes - TimeUnit.HOURS.toMinutes(hours), m);
            }
            // Send the return string
            return String.format("%d %s", hours, h);
        }
        return String.format("%d %s", minutes, m);
    }
}
