package com.gummer.launcher.util;

import org.junit.Test;

import java.net.URL;

import static org.junit.Assert.*;

/** Запасна адреса CDN (тікет #559). */
public class CdnTwinTest {
    @Test
    public void swapsBothWays() throws Exception {
        assertEquals("https://cdn.gummercraft.fun/v1/runtime/objects/a/b/x.dll?k=1", String.valueOf(CdnTwin.of(new URL("https://cdn.gummer.cc/v1/runtime/objects/a/b/x.dll?k=1"))));
        assertEquals("https://cdn.gummer.cc/launcher/install/release.json", String.valueOf(CdnTwin.of(new URL("https://cdn.gummercraft.fun/launcher/install/release.json"))));
    }

    @Test
    public void leavesTheRest() throws Exception {
        assertNull(CdnTwin.of(null));
        for (String u : new String[]{"https://cdn.modrinth.com/v1/a", "http://cdn.gummer.cc/v1/a", "https://cdn.gummer.cc:8443/v1/a",
                "https://cdn.gummercraft.fun/modpacks/packages-v2.php?key=1", "https://cdn.gummer.cc.example.com/v1/a"})
            assertNull(u, CdnTwin.of(new URL(u)));
    }

    @Test
    public void remembersTheBadHost() throws Exception {
        CdnTwin.reset();
        URL cc = new URL("https://cdn.gummer.cc/v1/a"), fun = new URL("https://cdn.gummercraft.fun/v1/a");
        assertFalse(CdnTwin.isBad(cc));
        assertTrue(CdnTwin.markBad(cc));
        assertFalse(CdnTwin.markBad(cc));
        assertTrue(CdnTwin.isBad(cc));
        assertFalse(CdnTwin.isBad(fun));
        CdnTwin.reset();
    }
}
