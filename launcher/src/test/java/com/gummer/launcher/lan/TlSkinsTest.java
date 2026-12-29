/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 29.12.2026: мод скінів TLauncher під обома назвами файла; чужі моди на скіни не чіпати. */
public class TlSkinsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Instance build(String name, String... mods) throws Exception {
        LauncherPrefs.init(tmp.getRoot());
        Instance i = new Instance();
        i.setName(name);
        i.setTitle(name);
        i.setInstalled(true);
        i.setLocal(true);
        i.setDir(tmp.newFolder(name));
        File dir = new File(i.getContentDir(), "mods");
        Files.createDirectories(dir.toPath());
        for (String m : mods) Files.write(new File(dir, m).toPath(), new byte[]{1});
        return i;
    }

    @Test
    public void turnsOffOnlyThatMod() throws Exception {
        Instance i = build("copy-a", "tlskincape_1.12.2-1.4.jar", "sodium.jar");
        assertTrue(TlSkins.asks(i));
        TlSkins.disable(i);
        assertFalse(TlSkins.asks(i));
        File dir = new File(i.getContentDir(), "mods");
        assertTrue(new File(dir, "sodium.jar").isFile());
        assertFalse(new File(dir, "tlskincape_1.12.2-1.4.jar").isFile());
        assertEquals("файл лишився, лише вимкнений", 2, dir.list().length);
    }

    @Test
    public void keepIsRememberedForThatBuildOnly() throws Exception {
        Instance a = build("copy-b", "tl_skin_cape_forge_1.20.1-1.32.jar"), b = build("copy-c", "tl_skin_cape_forge_1.20.1-1.32.jar");
        TlSkins.keep(a);
        assertFalse(TlSkins.asks(a));
        assertTrue(TlSkins.asks(b));
        assertFalse(TlSkins.asks(build("copy-d", "sodium.jar")));
    }

    @Test
    public void bothNames() {
        for (String s : new String[]{"tlskincape_1.12.2-1.4.jar", "tl_skin_cape_fabric_26.4.1-1.39.jar", "TLSkinCape-forge_1.20.1-1.32.jar",
                "tlauncher_custom_cape_skin_forge_1.16.5-1.25.jar"}) assertTrue(s, TlSkins.is(s));
    }

    @Test
    public void othersAreNotTouched() {
        for (String s : new String[]{"CustomSkinLoader_Fabric-14.21.jar", "skinlayers3d-1.7.4.jar", "subtle-effects.jar", "waveycapes-1.5.jar", "skinrestorer-2.2.jar"}) assertFalse(s, TlSkins.is(s));
    }
}
