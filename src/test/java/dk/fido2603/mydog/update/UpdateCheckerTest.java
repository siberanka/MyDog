package dk.fido2603.mydog.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateCheckerTest {
    @Test
    void extractsOnlyBoundedPlainReleaseTag() {
        assertEquals("v1.2.3", UpdateChecker.extractReleaseTag("{\"tag_name\":\"v1.2.3\"}").orElseThrow());
        assertTrue(UpdateChecker.extractReleaseTag("{\"name\":\"v1.2.3\"}").isEmpty());
        assertTrue(UpdateChecker.extractReleaseTag("{\"tag_name\":\"v1.2.3\\\"evil\"}").isEmpty());
        assertTrue(UpdateChecker.extractReleaseTag("x".repeat(65_537)).isEmpty());
    }
}
