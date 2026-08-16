package dk.fido2603.mydog.managers;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Identity-safe registry for one active operation per owner.
 *
 * <p>The caller owns thread confinement. Identity-aware removal prevents a late callback from
 * clearing a newer operation that happens to use the same owner UUID.</p>
 */
final class ActiveOperationRegistry<T> {
    private final Map<UUID, T> operations = new HashMap<>();

    T get(UUID ownerId) {
        return operations.get(ownerId);
    }

    boolean start(UUID ownerId, T operation) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(operation, "operation");
        if (operations.containsKey(ownerId)) return false;
        operations.put(ownerId, operation);
        return true;
    }

    boolean finish(UUID ownerId, T operation) {
        T current = operations.get(ownerId);
        if (current != operation) return false;
        operations.remove(ownerId);
        return true;
    }

    void clear() {
        operations.clear();
    }
}
