/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseBrowse;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 30.12.2026, тікет #778: Forgematica 0.4.5 з битим посиланням в описі зупиняє NeoForge. */
public class Ticket778Test {

    private static final String BAD = "modLoader=\"javafml\"\nissueTrackerURL=\"provider(?)/issues\"\n[[mods]]\nmodId=\"forgematica\"\ndisplayURL=\"provider(?)\"\n";
    private static final String GOOD = BAD.replace("provider(?)", "https://github.com/CagayakeGirls/litematica-neoforge");

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private File jar(String name, String... entries) throws Exception {
        File f = new File(dir.getRoot(), name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry(entries[i]));
                z.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return f;
    }

    @Test
    public void brokenLinkStopsTheLoader() throws Exception {
        String neo = "META-INF/neoforge.mods.toml", old = "META-INF/mods.toml";
        assertEquals("provider(?)/issues", BadDescriptor.link(jar("bad.jar", neo, BAD), "neoforge"));
        assertNull(BadDescriptor.link(jar("good.jar", neo, GOOD), "neoforge"));
        // кожен модлоадер читає свій файл
        File both = jar("both.jar", neo, GOOD, old, BAD);
        assertNull(BadDescriptor.link(both, "neoforge"));
        assertEquals("provider(?)/issues", BadDescriptor.link(both, "forge"));
        assertEquals("provider(?)/issues", BadDescriptor.link(jar("old.jar", old, BAD), "neoforge"));
        // Fabric цього не читає, без опису і не jar: не наша справа
        assertNull(BadDescriptor.link(both, "fabric"));
        assertNull(BadDescriptor.link(jar("none.jar", "a.txt", "x"), "neoforge"));
        assertNull(BadDescriptor.link(new File(dir.getRoot(), "missing.jar"), "neoforge"));
    }

    @Test
    public void onlyLinksTheLoaderParses() {
        assertNull(BadDescriptor.broken("displayURL=\"provider(?)\"\n")); // лише показується
        assertNull(BadDescriptor.broken("#issueTrackerURL=\"nothing\"\nissueTrackerURL=\"\"\n"));
        assertNull(BadDescriptor.broken("issueTrackerURL=\"http://my.issue.tracker/\" #optional\n  updateJSONURL='https://a.b/c.json'\n"));
        assertNull(BadDescriptor.broken("updateJSONURL=\"myurl.me\"\n"));
        assertEquals("${issues}", BadDescriptor.broken("issueTrackerURL = \"${issues}\"\n"));
        assertEquals("a.b/c", BadDescriptor.broken("[[mods]]\r\n    updateJSONURL=\"a.b/c\"\r\n"));
    }

    @Test
    public void knownBadFileIsNotOffered() {
        String f = "forgematica-0.4.5+mc1.21.10.jar";
        assertTrue(ModSets.knownBad(f, "1.21.10"));
        assertTrue(ModSets.knownBad(f, "1.21.9"));
        assertFalse(ModSets.knownBad("forgematica-0.4.3+mc1.21.10.jar", "1.21.10"));
        assertTrue(CurseBrowse.badFile(f, "1.21.10"));
        assertFalse(CurseBrowse.badFile("forgematica-0.4.3+mc1.21.10.jar", "1.21.10"));
    }
}
