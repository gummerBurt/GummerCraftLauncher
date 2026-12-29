/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import org.junit.Test;

import static org.junit.Assert.*;

/** 29.12.2026 (тікет #748): запасні шляхи дають те саме, що й management.dll. */
public class JvmTest {

    @Test
    public void fallbacksAgree() {
        assertTrue(Jvm.pid() > 0);
        assertEquals(Jvm.pid(), Jvm.pidFallback());
        assertTrue(Jvm.totalMemory() > 0);
        if (System.getProperty("os.name").startsWith("Windows")) assertEquals(Jvm.totalMemory(), Jvm.totalMemoryFallback());
        assertTrue(Jvm.startedAt() > 0 && Jvm.startedAt() <= System.currentTimeMillis());
    }
}
