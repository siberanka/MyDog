package dk.fido2603.mydog.managers;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PacketEventsNameDisplayBackendTest {
    @Test
    void unchangedPositionHasNoMovementCost() {
        Location location = new Location(null, 10.25D, 64.0D, -3.5D);

        assertEquals(0.0D, PacketEventsNameDisplayBackend.distanceSquared(
                10.25D, 64.0D, -3.5D, location));
    }

    @Test
    void movementDistanceUsesSquaredCoordinates() {
        Location location = new Location(null, 1.0D, 2.0D, 3.0D);

        assertTrue(PacketEventsNameDisplayBackend.distanceSquared(0.0D, 0.0D, 0.0D, location) > 0.0D);
    }
}
