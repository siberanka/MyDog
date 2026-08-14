package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PacketEventsPetNametagInheritanceBridgeTest {
    @Test
    void identifiesOnlyPresentUuidValues() {
        assertTrue(PacketEventsPetNametagInheritanceBridge.isPresentOwnerUuidValue(
                Optional.of(UUID.randomUUID())));
    }

    @Test
    void preservesAnExplicitOwnerClear() {
        assertFalse(PacketEventsPetNametagInheritanceBridge.isPresentOwnerUuidValue(Optional.empty()));
    }

    @Test
    void rejectsNonUuidPayloadsDefensively() {
        assertFalse(PacketEventsPetNametagInheritanceBridge.isPresentOwnerUuidValue(Optional.of("uuid")));
        assertFalse(PacketEventsPetNametagInheritanceBridge.isPresentOwnerUuidValue(UUID.randomUUID()));
        assertFalse(PacketEventsPetNametagInheritanceBridge.isPresentOwnerUuidValue(null));
    }
}
