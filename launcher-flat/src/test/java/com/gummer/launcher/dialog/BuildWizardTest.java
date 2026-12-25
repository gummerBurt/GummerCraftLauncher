/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: які версії радить майстер нової збірки. */
public class BuildWizardTest {

    private static final List<String> ALL = Arrays.asList("26.4.1", "26.4", "26.2", "26.1.2", "1.21.11", "1.21.4", "1.21.1", "1.20.4", "1.20.1", "1.19.2",
            "1.18.2", "1.16.5", "1.12.2", "1.7.10");

    @Test
    public void bestFirstThenNewest() {
        for (String loader : new String[]{"fabric", "forge", "neoforge", "quilt"}) {
            List<String> s = BuildWizard.shown(loader, ALL);
            assertEquals(6, s.size());
            assertEquals("26.4.1", s.get(1));
            assertEquals(s.size(), new HashSet<String>(s).size());
            assertEquals("wizard.version.best", BuildWizard.note(loader, s.get(0), ALL));
            assertEquals("wizard.version.newest", BuildWizard.note(loader, s.get(1), ALL));
        }
        assertEquals("1.20.1", BuildWizard.shown("forge", ALL).get(0));
        assertEquals("wizard.version.classic", BuildWizard.note("forge", "1.12.2", ALL));
    }

    @Test
    public void vanillaNewestFirst() {
        List<String> s = BuildWizard.shown(BuildWizard.VANILLA, ALL);
        assertEquals("26.4.1", s.get(0));
        assertEquals("wizard.version.popular", BuildWizard.note(BuildWizard.VANILLA, s.get(1), ALL));
    }

    @Test
    public void onlyWhatLauncherInstalls() {
        assertEquals(Arrays.asList("1.20.1", "1.21.1"), BuildWizard.shown("forge", Arrays.asList("1.21.1", "1.20.1")));
        assertEquals(Collections.singletonList("1.7.10"), BuildWizard.shown("fabric", Collections.singletonList("1.7.10")));
        assertTrue(BuildWizard.shown("fabric", Collections.<String>emptyList()).isEmpty());
        assertEquals("Minecraft 1.21.1", BuildWizard.kindOf(BuildWizard.VANILLA, "1.21.1"));
        assertEquals("NeoForge 1.21.1", BuildWizard.kindOf("neoforge", "1.21.1"));
    }
}
