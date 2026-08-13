package dk.fido2603.mydog.utils;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeUtilsTest {
    @Test
    void splitsDurationWithoutHardcodedLanguage() {
        long duration = TimeUnit.DAYS.toMillis(1) + TimeUnit.HOURS.toMillis(2) + TimeUnit.MINUTES.toMillis(3);
        assertEquals(new TimeUtils.DurationParts(1, 2, 3), TimeUtils.splitMillis(duration));
    }
}
