/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 28.12.2026 (TikTok, Meowz): збірки з FreesmLauncher та інших форків Prism. */
public class PrismForksTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void text(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private static void build(File instances, String name) throws IOException {
        File d = new File(instances, name);
        text(new File(d, "instance.cfg"), "[General]\nname=" + name + "\n");
        text(new File(d, "mmc-pack.json"), "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.21.1\"},"
                + "{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"0.16.9\"}]}");
        text(new File(d, "minecraft/options.txt"), "fov:0.0\n");
    }

    private static List<String> names(List<LauncherImport.Found> l) {
        List<String> out = new ArrayList<String>();
        for (LauncherImport.Found f : l) out.add(f.source + "/" + f.title + "/" + f.mc + "/" + f.loader);
        java.util.Collections.sort(out);
        return out;
    }

    @Test
    public void everyForkIsFound() throws IOException {
        File data = tmp.newFolder("Roaming"), far = tmp.newFolder("Games");
        build(new File(data, "FreesmLauncher/instances"), "Freesm");
        build(new File(data, "PrismLauncher/instances"), "Prism");
        build(new File(data, "PolyMC/instances"), "Poly");
        // збірки в іншій теці: налаштування форка лежать у файлі з його назвою
        text(new File(data, "PollyMC/pollymc.cfg"), "[General]\nInstanceDir=" + far.getPath().replace('\\', '/') + "\n");
        build(far, "Far");
        // чужа тека instances без збірок Prism не заважає
        text(new File(data, "Other/instances/x/readme.txt"), "x");
        List<LauncherImport.Found> l = new ArrayList<LauncherImport.Found>();
        LauncherImport.scanPrisms(data, l);
        assertEquals(java.util.Arrays.asList("FreesmLauncher/Freesm/1.21.1/fabric", "PollyMC/Far/1.21.1/fabric",
                "PolyMC/Poly/1.21.1/fabric", "Prism Launcher/Prism/1.21.1/fabric"), names(l));
    }

    @Test
    public void portableFolderPickedByHand() throws IOException {
        File app = tmp.newFolder("FreesmLauncher");
        build(new File(app, "UserData/instances"), "Portable");
        assertEquals(java.util.Collections.singletonList("FreesmLauncher/Portable/1.21.1/fabric"), names(LauncherImport.detect(app)));
        assertTrue(LauncherImport.detect(tmp.newFolder("Empty")).isEmpty());
    }
}
