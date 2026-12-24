/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Такт довгої анімації: рівно кожен чи кожен другий-третій кадр монітора. */
public class BeatTest {

    private static long fps(int hz, boolean lite) {
        return Math.round(1e9 / Beat.period(1000000000L / hz, lite));
    }

    @Test
    public void everyWholeFrame() {
        assertEquals(60, fps(60, false));
        assertEquals(75, fps(75, false));
        assertEquals(72, fps(144, false));
        assertEquals(83, fps(165, false));
        assertEquals(80, fps(240, false));
    }

    @Test
    public void lightLook() {
        assertEquals(30, fps(60, true));
        assertEquals(33, fps(165, true));
    }
}
