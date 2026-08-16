package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActiveOperationRegistryTest {
    @Test
    void repeatedRequestReusesActiveOperationAndLateCompletionCannotClearReplacement() {
        ActiveOperationRegistry<Object> registry = new ActiveOperationRegistry<>();
        UUID owner = UUID.randomUUID();
        EqualOperation activeSearch = new EqualOperation("same-value");
        EqualOperation repeatedRequest = new EqualOperation("same-value");

        assertTrue(registry.start(owner, activeSearch));
        assertFalse(registry.start(owner, repeatedRequest));
        assertSame(activeSearch, registry.get(owner));
        assertFalse(registry.finish(owner, repeatedRequest));
        assertSame(activeSearch, registry.get(owner));
        assertTrue(registry.finish(owner, activeSearch));

        assertTrue(registry.start(owner, repeatedRequest));
        assertSame(repeatedRequest, registry.get(owner));
    }

    private record EqualOperation(String value) { }
}
