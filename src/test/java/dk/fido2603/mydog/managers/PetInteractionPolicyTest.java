package dk.fido2603.mydog.managers;

import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PetInteractionPolicyTest {
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    @Test
    void cancelsOnlyOwnersDuplicateOffHandInteractionForMyDog() {
        assertTrue(CompatibilityManager.shouldCancelDuplicateOwnerInteraction(
                true, true, OWNER, OWNER, EquipmentSlot.OFF_HAND));
        assertFalse(CompatibilityManager.shouldCancelDuplicateOwnerInteraction(
                true, true, OWNER, OWNER, EquipmentSlot.HAND));
        assertFalse(CompatibilityManager.shouldCancelDuplicateOwnerInteraction(
                true, true, OWNER, OTHER, EquipmentSlot.OFF_HAND));
    }

    @Test
    void leavesVanillaInteractionUntouchedWithoutActiveBridgeOrOwnership() {
        assertFalse(CompatibilityManager.shouldCancelDuplicateOwnerInteraction(
                false, true, OWNER, OWNER, EquipmentSlot.OFF_HAND));
        assertFalse(CompatibilityManager.shouldCancelDuplicateOwnerInteraction(
                true, false, OWNER, OWNER, EquipmentSlot.OFF_HAND));
        assertFalse(CompatibilityManager.shouldCancelDuplicateOwnerInteraction(
                true, true, null, OWNER, EquipmentSlot.OFF_HAND));
    }
}
