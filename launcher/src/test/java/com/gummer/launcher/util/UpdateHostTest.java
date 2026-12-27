/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import org.junit.Test;

import java.net.URL;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 27.12.2026: установник лаунчера лише з нашого домену. */
public class UpdateHostTest {

    @Test
    public void onlyOurHosts() throws Exception {
        assertTrue(LauncherJreUpdate.ours(new URL("https://launch.gummercraft.fun/install/GummerCraft-1.40.0.exe")));
        assertTrue(LauncherJreUpdate.ours(new URL("https://gummercraft.fun/a.exe")));
        for (String s : new String[]{"https://evilgummercraft.fun/a.exe", "https://cdn.gummer.cc/a.exe", "https://evilgummer.cc/a.exe",
                "http://launch.gummercraft.fun/a.exe", "https://gummercraft.fun.evil.com/a.exe"}) {
            assertFalse(s, LauncherJreUpdate.ours(new URL(s)));
        }
        for (String s : LauncherJreUpdate.INFO_URLS) assertTrue(s, LauncherJreUpdate.ours(new URL(s)));
    }
}
