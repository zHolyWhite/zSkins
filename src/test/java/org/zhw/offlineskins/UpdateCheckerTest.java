package org.zhw.offlineskins;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {

    @Test
    void comparesVersionNumbers() {
        assertTrue(UpdateChecker.isNewer("1.10.0", "1.9.2"));
        assertTrue(UpdateChecker.isNewer("1.0.1", "1.0.0"));
        assertTrue(UpdateChecker.isNewer("2.0", "1.9.9"));
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.0.0"));
        assertFalse(UpdateChecker.isNewer("1.0.0-beta", "1.0.0"));
        assertFalse(UpdateChecker.isNewer("0.9.0", "1.0.0"));
        assertFalse(UpdateChecker.isNewer("1.0.0+1.21.1", "1.0.0"), "the Minecraft suffix is not a newer plugin");
        assertTrue(UpdateChecker.isNewer("1.0.1+26.3", "1.0.0+26.3"));
    }
}
