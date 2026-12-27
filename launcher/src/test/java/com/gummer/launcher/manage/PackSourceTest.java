/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 27.12.2026: звідки модпак гравця: те, що бачать інші, відкриває каталог. */
public class PackSourceTest {

    @Test
    public void sourceOfBuild() {
        assertEquals("mr:J1obrPL3", PackSource.of("J1obrPL3", false));
        assertEquals("cf:925200", PackSource.of("cf-925200", true));
        assertEquals("cf:925200", PackSource.of("cf-925200", false));
        assertEquals("zip CurseForge з диска без номера", "", PackSource.of("", true));
        assertEquals("номер CurseForge без префікса не Modrinth", "", PackSource.of("925200123", true));
        assertEquals("", PackSource.of("cf-abc", true));
        assertEquals("власна збірка", "", PackSource.of(null));
    }

    @Test
    public void onlyKnownSourcesAreClickable() {
        assertTrue(PackSource.known("mr:J1obrPL3"));
        assertTrue(PackSource.known("cf:925200"));
        for (String bad : new String[]{null, "", "mr:", "cf:abc", "mr:../../x", "xx:123456", "cf:1"}) assertFalse(String.valueOf(bad), PackSource.known(bad));
    }
}
