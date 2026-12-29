/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import static org.junit.Assert.*;

/** 29.12.2026: «Керування» і «Моди» живуть поруч з живим вікном; коли список перечитано, старе вікно не затирає нове. */
public class ManageFollowTest {

    private static Instance build(String version, boolean installed) {
        Instance i = new Instance();
        i.setName("copy-a");
        i.setVersion(version);
        i.setInstalled(installed);
        return i;
    }

    @Test
    public void sameBuildStays() {
        Instance a = build("1.20.1", true);
        assertFalse(ManageFollow.stale(a, a));
        assertFalse(ManageFollow.stale(a, build("1.20.1", true)));
    }

    @Test
    public void changedOrGoneCloses() {
        Instance a = build("1.20.1", true);
        assertTrue(ManageFollow.stale(a, null));
        assertTrue(ManageFollow.stale(a, build("1.21.1", true)));
        assertTrue(ManageFollow.stale(a, build("1.20.1", false)));
    }
}
