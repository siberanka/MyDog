package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class LoadedEntityIndexTest {
    @Test
    void returnsAnObservedEntityWithoutDependingOnAnExternalLookup() {
        LoadedEntityIndex<Object> index = new LoadedEntityIndex<>();
        UUID id = UUID.randomUUID();
        Object entity = new Object();

        index.remember(id, entity);

        assertSame(entity, index.resolve(id, ignored -> true));
        assertEquals(1, index.size());
    }

    @Test
    void evictsAnEntityThatIsNoLongerUsable() {
        LoadedEntityIndex<Object> index = new LoadedEntityIndex<>();
        UUID id = UUID.randomUUID();
        index.remember(id, new Object());

        assertNull(index.resolve(id, ignored -> false));
        assertEquals(0, index.size());
    }

    @Test
    void anOldUnloadEventCannotRemoveANewerEntityWithTheSameUuid() {
        LoadedEntityIndex<Object> index = new LoadedEntityIndex<>();
        UUID id = UUID.randomUUID();
        Object oldEntity = new Object();
        Object newEntity = new Object();
        index.remember(id, newEntity);

        index.forget(id, oldEntity);

        assertSame(newEntity, index.resolve(id, ignored -> true));
    }
}
