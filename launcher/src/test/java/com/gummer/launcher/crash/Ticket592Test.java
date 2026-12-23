package com.gummer.launcher.crash;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 22.12.2026 (тікет #592): вбудована «Intel(R) HD Graphics» без номера моделі. */
public class Ticket592Test {

    @Test
    public void bareIntelOnly() {
        assertTrue(CrashAnalyzer.bareIntel(Collections.singletonList("Intel(R) HD Graphics")));
        assertTrue(CrashAnalyzer.bareIntel(Collections.singletonList("Intel(R) HD Graphics Family")));
        assertFalse(CrashAnalyzer.bareIntel(Collections.singletonList("Intel(R) HD Graphics 620")));
        assertFalse(CrashAnalyzer.bareIntel(Collections.singletonList("Intel(R) UHD Graphics")));
        assertFalse(CrashAnalyzer.bareIntel(Arrays.asList("Intel(R) HD Graphics", "NVIDIA GeForce GT 540M")));
        assertFalse(CrashAnalyzer.bareIntel(Collections.<String>emptyList()));
    }
}
