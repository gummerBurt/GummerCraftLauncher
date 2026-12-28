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
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** 28.12.2026 (тікет #726): гравець обрав теку Millida Launcher, а перенеслась лише одна порожня збірка з versions. */
public class MillidaImportTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void text(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private static void root(File root) throws IOException {
        text(new File(root, "versions/1.8-forge1.8-11.14.4.1563/1.8-forge1.8-11.14.4.1563.json"),
                "{\"id\":\"1.8-forge1.8-11.14.4.1563\",\"inheritsFrom\":\"1.8\"}");
        text(new File(root, "assets/indexes/1.8.json"), "{}");
        text(new File(root, "profiles/Moyazbirka/millida-settings.json"),
                "{\"name\":\"Моя збірка\",\"version\":\"1.20.1\",\"loader\":\"forge\",\"loaderVersion\":\"47.4.10\",\"icon\":\"\"}");
        text(new File(root, "profiles/Moyazbirka/saves/World/level.dat"), "x");
        text(new File(root, "profiles/Fab/millida-settings.json"),
                "{\"name\":\"Fab\",\"version\":\"1.21.1\",\"loader\":\"fabric\",\"loaderVersion\":\"\"}");
        text(new File(root, "profiles/Van/millida-settings.json"), "{\"name\":\"Van\",\"version\":\"1.8\",\"loader\":\"vanilla\"}");
    }

    private static List<String> names(List<LauncherImport.Found> l) {
        List<String> out = new ArrayList<String>();
        for (LauncherImport.Found f : l) out.add(f.source + "/" + f.title + "/" + f.mc + "/" + f.loader + "/" + f.loaderVersion);
        java.util.Collections.sort(out);
        return out;
    }

    private static final List<String> ALL = Arrays.asList("Millida Launcher/Fab/1.21.1/fabric/null",
            "Millida Launcher/Van/1.8/vanilla/null", "Millida Launcher/Моя збірка/1.20.1/forge/1.20.1-47.4.10");

    @Test
    public void folderPickedByHand() throws IOException {
        File root = tmp.newFolder("Milida");
        root(root);
        List<LauncherImport.Found> l = LauncherImport.detect(root);
        assertEquals(ALL, names(l));
        for (LauncherImport.Found f : l) assertNull(f.title, f.problem);
        assertEquals(ALL, names(LauncherImport.detect(new File(root, "profiles"))));
    }

    @Test
    public void foundByItself() throws IOException {
        File data = tmp.newFolder("net.millida.launcher"), far = tmp.newFolder("Far");
        root(far);
        text(new File(data, "game-root.txt"), far.getPath() + "\n");
        List<LauncherImport.Found> l = new ArrayList<LauncherImport.Found>();
        LauncherImport.scanMillida(data, l);
        assertEquals(ALL, names(l));
        // тека за замовчуванням, без game-root.txt; і вибір самої теки даних
        File plain = tmp.newFolder("plain");
        root(new File(plain, "minecraft"));
        assertEquals(ALL, names(LauncherImport.detect(plain)));
    }

    /** Звичайна .minecraft з текою profiles лишається за старими правилами. */
    @Test
    public void ordinaryDotMinecraftIsNotTouched() throws IOException {
        File dot = tmp.newFolder("dot");
        text(new File(dot, "versions/1.20.1/1.20.1.json"), "{\"id\":\"1.20.1\"}");
        text(new File(dot, "assets/indexes/5.json"), "{}");
        text(new File(dot, "profiles/x/readme.txt"), "x");
        List<LauncherImport.Found> l = LauncherImport.detect(dot);
        assertEquals(1, l.size());
        assertEquals("1.20.1", l.get(0).mc);
    }
}
