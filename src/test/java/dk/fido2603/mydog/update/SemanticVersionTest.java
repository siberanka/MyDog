package dk.fido2603.mydog.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SemanticVersionTest {
    @Test
    void releaseTagsCompareNumerically() {
        SemanticVersion current = SemanticVersion.parse("1.9.9").orElseThrow();
        SemanticVersion latest = SemanticVersion.parse("v1.10.0").orElseThrow();
        assertTrue(latest.compareTo(current) > 0);
    }

    @Test
    void stableReleaseIsNewerThanPrerelease() {
        SemanticVersion prerelease = SemanticVersion.parse("1.0.0-rc.2").orElseThrow();
        SemanticVersion stable = SemanticVersion.parse("1.0.0").orElseThrow();
        assertTrue(stable.compareTo(prerelease) > 0);
    }

    @Test
    void malformedOrOverflowingVersionsAreRejected() {
        assertTrue(SemanticVersion.parse("latest").isEmpty());
        assertTrue(SemanticVersion.parse("1.0").isEmpty());
        assertTrue(SemanticVersion.parse("1.0.0-rc..1").isEmpty());
        assertTrue(SemanticVersion.parse("1.0.0-01").isEmpty());
        assertTrue(SemanticVersion.parse("999999999999.0.0").isEmpty());
    }
}
