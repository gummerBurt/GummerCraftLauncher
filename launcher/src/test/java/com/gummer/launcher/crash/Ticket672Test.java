/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026 (тікет #672): 0xC000041D це той самий нативний збій, але під час обробки події вікна. */
public class Ticket672Test {

    @Test
    public void windowCallbackCrashIsNative() {
        assertTrue(CrashAnalyzer.nativeCrash(0xC000041D));
        assertTrue(CrashAnalyzer.nativeCrash(0xC0000005));
        assertTrue(CrashAnalyzer.nativeCrash(0xC0000409));
        assertFalse(CrashAnalyzer.nativeCrash(0));
        assertFalse(CrashAnalyzer.nativeCrash(1));
        assertFalse(CrashAnalyzer.nativeCrash(-1));
    }
}
