package dk.fido2603.mydog.managers;

import org.bukkit.entity.Entity;

/** Optional packet bridge kept behind a MyDog-owned type so PacketEvents remains a soft dependency. */
interface PetNametagInheritanceBridge extends AutoCloseable {
    boolean track(Entity entity);

    boolean isTracked(Entity entity);

    void untrack(Entity entity);

    boolean usable();

    @Override
    void close();
}
