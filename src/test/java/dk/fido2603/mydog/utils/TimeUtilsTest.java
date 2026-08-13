package dk.fido2603.mydog.utils;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeUtilsTest {
    @Test
    void formatsDurationInTurkish() {
        long duration = TimeUnit.DAYS.toMillis(1) + TimeUnit.HOURS.toMillis(2) + TimeUnit.MINUTES.toMillis(3);
        assertEquals("1 gün, 2 saat ve 3 dakika", TimeUtils.parseMillisToUFString(duration));
    }
}
