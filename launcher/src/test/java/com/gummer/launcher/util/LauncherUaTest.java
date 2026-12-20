package com.gummer.launcher.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 17.12.2026: у User-Agent лаунчера його власна версія, а не версія стартера, з якого він запущений. */
public class LauncherUaTest {

    @Test
    public void replacesStarterVersion() {
        assertEquals("GCLauncher/1.46.0 (Windows 11; os x64; java 17 x64 bundled; +https://gummercraft.fun/)",
                LauncherUa.withVersion("GCLauncher/1.40.0 (Windows 11; os x64; java 17 x64 bundled; +https://gummercraft.fun/)", "1.46.0"));
    }

    @Test
    public void keepsOtherStrings() {
        assertEquals("GummerCraftLauncher", LauncherUa.withVersion("GummerCraftLauncher", "1.46.0"));
        assertEquals("GCLauncher/1.40.0 (Linux)", LauncherUa.withVersion("GCLauncher/1.40.0 (Linux)", "@" + "version@"));
        assertEquals("GCLauncher/1.46.0", LauncherUa.withVersion("GCLauncher/1.40.0", "1.46.0"));
    }

    @Test
    public void builtConstantCarriesThisModuleVersion() {
        assertTrue(LauncherUa.USER_AGENT, LauncherUa.USER_AGENT.startsWith("GCLauncher/"));
    }
}
