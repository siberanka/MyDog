package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManagedEntityStackPolicyTest {
    private static final UUID DOG = UUID.fromString("44d27251-de40-4afc-9014-a849ea611c0e");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void protectsManagedDogAsStackSourceOrTarget() {
        Set<UUID> managed = Set.of(DOG);

        assertTrue(ManagedEntityStackPolicy.shouldCancel(managed, DOG, OTHER));
        assertTrue(ManagedEntityStackPolicy.shouldCancel(managed, OTHER, DOG));
    }

    @Test
    void leavesUnrelatedEntitiesAndMissingIdsUntouched() {
        assertFalse(ManagedEntityStackPolicy.shouldCancel(Set.of(DOG), OTHER, null));
        assertFalse(ManagedEntityStackPolicy.shouldCancel(Set.of(), DOG, OTHER));
    }
}
