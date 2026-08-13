package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompatibilityManagerTest {
    @Test
    void keepsNormalCadenceWhenServerIsHealthy() {
        assertEquals(1, CompatibilityManager.monitorStride(20.0D));
        assertEquals(1, CompatibilityManager.monitorStride(18.5D));
    }

    @Test
    void backsOffAsServerLoadIncreases() {
        assertEquals(2, CompatibilityManager.monitorStride(18.49D));
        assertEquals(4, CompatibilityManager.monitorStride(16.49D));
    }

    @Test
    void usesNormalCadenceWhenTpsSampleIsUnavailable() {
        assertEquals(1, CompatibilityManager.monitorStride(Double.NaN));
    }
}
