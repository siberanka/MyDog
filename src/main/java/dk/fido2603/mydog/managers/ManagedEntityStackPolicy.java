package dk.fido2603.mydog.managers;

import java.util.Set;
import java.util.UUID;

/** Pure decision rule used by optional stacker bridges. */
final class ManagedEntityStackPolicy {
    private ManagedEntityStackPolicy() {
    }

    static boolean shouldCancel(Set<UUID> managedIds, UUID sourceId, UUID targetId) {
        return managedIds != null
                && (sourceId != null && managedIds.contains(sourceId)
                || targetId != null && managedIds.contains(targetId));
    }
}
