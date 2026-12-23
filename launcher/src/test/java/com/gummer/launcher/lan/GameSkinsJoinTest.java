/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import org.junit.Test;

import static org.junit.Assert.*;

/** 22.12.2026 (гаммер у 26.2: «Не те шо плаща нема, ше й скін не мій»): чого немає в ніка гри, береться з акаунта. */
public class GameSkinsJoinTest {

    private static final String[] ACC = {"v", "s", "gc", "capeA"};

    @Test
    public void nothingOfItsOwn() {
        assertArrayEquals(ACC, GameSkins.join(null, ACC));
    }

    @Test
    public void ownSkinKeepsAndGetsCape() {
        assertArrayEquals(new String[]{"v1", "s1", "dayz", "capeA"}, GameSkins.join(new String[]{"v1", "s1", "dayz", null}, ACC));
    }

    @Test
    public void ownCapeKeepsAndGetsSkin() {
        assertArrayEquals(new String[]{"v", "s", "gc", "cape1"}, GameSkins.join(new String[]{null, null, null, "cape1"}, ACC));
    }

    @Test
    public void fullOrNoAccountIsUntouched() {
        String[] own = {"v1", "s1", "gc", "cape1"}, bare = {"v1", "s1", "gc", null};
        assertSame(own, GameSkins.join(own, ACC));
        assertSame(bare, GameSkins.join(bare, null));
        assertSame(bare, GameSkins.join(bare, new String[]{"v", "s", "gc", null}));
        assertNull(GameSkins.join(null, null));
    }
}
