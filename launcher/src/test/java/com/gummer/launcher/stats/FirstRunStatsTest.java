/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.stats;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** 01.01.2027: подія про перший запуск несе лише наші слова і числа. */
public class FirstRunStatsTest {

    @Test
    public void onlyOurWordsAndNumbers() {
        assertEquals("e=fr&p=start&c=new&s=4&r=new&d=moved&t=37",
                LaunchStats.firstQuery("start", "c", "new", "s", "4", "r", "new", "d", "moved", "t", "37"));
        assertEquals("e=fr&p=ready&r=play&k=-&t=2", LaunchStats.firstQuery("ready", "r", "play", "k", "-", "t", "2"));
    }

    @Test
    public void nothingIsSentWithAnythingElse() {
        assertNull("назва збірки", LaunchStats.firstQuery("ready", "r", "Моя збірка"));
        assertNull("шлях", LaunchStats.firstQuery("start", "d", "D:\\GummerCraft"));
        assertNull(LaunchStats.firstQuery("start", "d", "a&i=1"));
        assertNull(LaunchStats.firstQuery("start", "d", null));
        assertNull("довге слово", LaunchStats.firstQuery("start", "d", "abcdefghijklmn"));
    }
}
