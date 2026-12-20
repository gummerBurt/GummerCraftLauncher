/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;

/** 17.12.2026: другий лаунчер з тією самою текою не бере launcher.log першого. */
public class LauncherLogLockTest {

    @Test
    public void secondLauncherGetsOwnSlot() throws Exception {
        File dir = Files.createTempDirectory("gc-loglock").toFile();
        assertEquals(0, LauncherLogFile.lockSlot(dir));
        assertEquals(1, LauncherLogFile.lockSlot(dir));
        assertEquals(2, LauncherLogFile.lockSlot(dir));
    }
}
