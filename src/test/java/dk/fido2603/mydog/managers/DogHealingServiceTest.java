package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DogHealingServiceTest {
    @Test
    void oneSteakNeverHealsMoreThanVanillaWolfAmount() {
        assertEquals(2.0D, DogHealingService.allowedHeal(4.0D, 20.0D, 50.0D, 2.0D));
    }

    @Test
    void finalSteakOnlyFillsMissingHealth() {
        assertEquals(0.5D, DogHealingService.allowedHeal(19.5D, 20.0D, 2.0D, 2.0D));
    }

    @Test
    void invalidAndNonPositiveEventAmountsFailClosed() {
        assertEquals(0.0D, DogHealingService.allowedHeal(10.0D, 20.0D, Double.NaN, 2.0D));
        assertEquals(0.0D, DogHealingService.allowedHeal(10.0D, 20.0D, Double.POSITIVE_INFINITY, 2.0D));
        assertEquals(0.0D, DogHealingService.allowedHeal(10.0D, 20.0D, -1.0D, 2.0D));
        assertEquals(0.0D, DogHealingService.allowedHeal(10.0D, 20.0D, 2.0D, Double.NaN));
    }

    @Test
    void fullOrCorruptHealthStateCannotConsumeHealing() {
        assertEquals(0.0D, DogHealingService.allowedHeal(20.0D, 20.0D, 2.0D, 2.0D));
        assertEquals(0.0D, DogHealingService.allowedHeal(21.0D, 20.0D, 2.0D, 2.0D));
        assertEquals(0.0D, DogHealingService.allowedHeal(10.0D, Double.NaN, 2.0D, 2.0D));
    }
}
