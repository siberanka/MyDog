package dk.fido2603.mydog.utils;

import java.util.concurrent.TimeUnit;

public final class TimeUtils {
    private TimeUtils() {
    }

    public static DurationParts splitMillis(long millis) {
        long safeMillis = Math.max(0L, millis);
        long totalHours = TimeUnit.MILLISECONDS.toHours(safeMillis);
        long days = TimeUnit.MILLISECONDS.toDays(safeMillis);
        long hours = totalHours - TimeUnit.DAYS.toHours(days);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(safeMillis) - TimeUnit.HOURS.toMinutes(totalHours);
        return new DurationParts(days, hours, minutes);
    }

    public record DurationParts(long days, long hours, long minutes) {
    }
}
