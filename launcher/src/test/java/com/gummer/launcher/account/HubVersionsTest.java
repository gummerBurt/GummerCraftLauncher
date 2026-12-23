/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.modrinth.HubPack;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

import static org.junit.Assert.*;

/** Версії збірок «Спільноти» і оновлення вже встановлених (21.12.2026). */
public class HubVersionsTest {
    private static final String LIST = "{\"ver\":4,\"sha\":\"ab\",\"size\":7,\"mc\":\"1.20.1\",\"loader\":\"fabric\",\"at\":1797880000,\"versions\":["
            + "{\"ver\":4,\"at\":1797880000,\"news\":\"Додано Create\"},{\"ver\":3,\"at\":1797780000,\"news\":\"\"},{\"ver\":2,\"at\":1797680000,\"news\":\"Менше лагів\"}]}";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Before
    public void lang() {
        SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher_uk_ua", new Locale("uk", "UA"));
    }

    private Instance build(String json) throws Exception {
        File d = tmp.newFolder();
        Files.write(new File(d, "mrpack.json").toPath(), json.getBytes(StandardCharsets.UTF_8));
        Instance in = new Instance();
        in.setName("mrpack-" + d.getName());
        in.setDir(d);
        return in;
    }

    @Test
    public void showsOnlyWhatIsNewSinceMyVersion() throws Exception {
        Hub.Versions v = new Hub.Versions(new ObjectMapper().readTree(LIST));
        assertEquals(4, v.ver);
        String all = HubPack.changelog(v.list, 1), last = HubPack.changelog(v.list, 2);
        assertTrue(all, all.contains("Додано Create") && all.contains("Менше лагів") && all.startsWith("Версія 4 ("));
        assertFalse(all, all.contains("Версія 3")); // автор нічого не написав
        assertFalse(last, last.contains("Менше лагів"));
        assertNull(HubPack.changelog(v.list, 4));
    }

    @Test
    public void knowsWhichPublicationTheBuildCameFrom() throws Exception {
        Instance hub = build("{\"mc\":\"1.20.1\",\"loader\":\"fabric\",\"hub\":\"aaaaaaaaaaaaaaaaaaaaaaaa\",\"hubVer\":3}");
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaa", HubPack.idOf(hub));
        assertEquals(3, HubPack.versionOf(hub));
        Instance other = build("{\"mc\":\"1.20.1\",\"loader\":\"fabric\"}");
        assertEquals("", HubPack.idOf(other));
        assertEquals(0, HubPack.versionOf(other));
        assertEquals(0, HubPack.versionOf(null));
    }

    @Test
    public void anotherGameIsNeverUpdatedInPlace() throws Exception {
        Instance in = build("{\"mc\":\"1.20.1\",\"loader\":\"fabric\",\"hub\":\"aaaaaaaaaaaaaaaaaaaaaaaa\",\"hubVer\":3}");
        assertTrue(HubPack.sameGame(in, "1.20.1", "fabric"));
        assertFalse(HubPack.sameGame(in, "1.21.1", "fabric"));
        assertFalse(HubPack.sameGame(in, "1.20.1", "forge"));
        Instance plain = build("{\"mc\":\"1.20.1\",\"loader\":\"vanilla\",\"hub\":\"aaaaaaaaaaaaaaaaaaaaaaaa\"}");
        assertTrue(HubPack.sameGame(plain, "1.20.1", ""));
        assertEquals(1, HubPack.versionOf(plain)); // встановлена до появи версій
    }
}
