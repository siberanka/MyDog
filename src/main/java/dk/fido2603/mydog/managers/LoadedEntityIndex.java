package dk.fido2603.mydog.managers;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Main-thread index for entities that have already been observed through Bukkit's
 * load lifecycle. Entries are removed as soon as their entity unloads or fails
 * validation, so the index is bounded by the number of currently loaded managed
 * entities.
 */
final class LoadedEntityIndex<T> {
    private final Map<UUID, T> entries = new HashMap<>();

    void remember(UUID entityId, T entity) {
        if (entityId != null && entity != null) entries.put(entityId, entity);
    }

    T resolve(UUID entityId, Predicate<T> validator) {
        if (entityId == null) return null;
        T entity = entries.get(entityId);
        if (entity == null) return null;
        if (validator.test(entity)) return entity;
        entries.remove(entityId, entity);
        return null;
    }

    void forget(UUID entityId) {
        if (entityId != null) entries.remove(entityId);
    }

    void forget(UUID entityId, T expectedEntity) {
        if (entityId != null && expectedEntity != null) entries.remove(entityId, expectedEntity);
    }

    int size() {
        return entries.size();
    }

    void clear() {
        entries.clear();
    }
}
