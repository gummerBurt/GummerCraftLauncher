/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.manage.LauncherImport;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: що пропонує перший запуск. */
public class FirstRunTest {

    @Test
    public void asksOnlyAboutWhatIsFound() {
        assertTrue("переносити нічого: одразу нова збірка", FirstRun.choices(0, 0).isEmpty());
        assertEquals(Arrays.asList(FirstRun.BUILDS, FirstRun.WORLDS, FirstRun.NEW), FirstRun.choices(7, 12));
        assertEquals(Arrays.asList(FirstRun.BUILDS, FirstRun.NEW), FirstRun.choices(1, 0));
    }

    @Test
    public void launchersOnce() {
        LauncherImport.Found a = new LauncherImport.Found(), b = new LauncherImport.Found(), c = new LauncherImport.Found();
        a.source = b.source = "TLauncher";
        c.source = "CurseForge";
        assertEquals("TLauncher, CurseForge", FirstRun.sources(Arrays.asList(a, b, c)));
        assertEquals("", FirstRun.sources(Collections.<LauncherImport.Found>emptyList()));
    }
}
