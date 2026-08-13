package dk.fido2603.mydog.managers;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Wolf;

import java.util.UUID;

interface NameDisplayPacketBackend {
    void sync(Wolf wolf, Component name, Location location);

    void remove(UUID wolfId);

    void resetViewer(UUID viewerId);

    void shutdown();

    String version();
}
