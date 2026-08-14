package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import java.util.List;

import static dk.fido2603.mydog.managers.TeamProtectionManager.Decision.*;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamProtectionManagerTest {
    @Test
    void anyNativeDenialWinsAcrossMultipleTeamPlugins() {
        assertTrue(TeamProtectionManager.blocksCombat(List.of(ALLOW, ABSTAIN, DENY), ALLOW));
    }

    @Test
    void explicitNativeFriendlyFireSkipsScoreboardFallback() {
        assertFalse(TeamProtectionManager.blocksCombat(List.of(ABSTAIN, ALLOW), DENY));
    }

    @Test
    void scoreboardOnlyDecidesWhenNativePluginsAbstain() {
        assertTrue(TeamProtectionManager.blocksCombat(List.of(ABSTAIN, ABSTAIN), DENY));
        assertFalse(TeamProtectionManager.blocksCombat(List.of(ABSTAIN), ALLOW));
        assertFalse(TeamProtectionManager.blocksCombat(List.of(), ABSTAIN));
    }
}
