/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 29.12.2026: яку збірку створити під перетягнутий мод ({@link ModNeeds}). */
public class ModNeedsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private int n;

    private static final Function<String, List<String>> VERSIONS = l -> {
        if ("forge".equals(l)) return Arrays.asList("1.21.1", "1.20.1", "1.19.2", "1.16.5", "1.12.2", "1.7.10");
        if ("neoforge".equals(l)) return Arrays.asList("1.21.11", "1.21.1", "1.20.4");
        return Arrays.asList("26.2", "1.21.11", "1.21.1", "1.21", "1.20.1", "1.19.2");
    };
    private static final Function<String, String[]> POPULAR = l -> "forge".equals(l) ? new String[]{"1.20.1", "1.12.2"} : new String[]{"1.21.1", "1.20.1"};

    private File zip(String name, String... entries) throws Exception {
        File f = new File(tmp.newFolder("z" + n++), name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (String e : entries) {
                int cut = e.indexOf('=');
                z.putNextEntry(new ZipEntry(e.substring(0, cut)));
                z.write(e.substring(cut + 1).replace('`', '"').getBytes(StandardCharsets.UTF_8));
            }
        }
        return f;
    }

    private static ModNeeds pick(String prefer, File... mods) {
        boolean[] guess = {false};
        List<Map<String, List<String>>> all = new java.util.ArrayList<Map<String, List<String>>>();
        for (File f : mods) all.add(ModNeeds.byFile(ModInfo.of(f), f.getName(), VERSIONS, guess));
        return ModNeeds.choose(all, POPULAR, prefer, guess[0]);
    }

    private static String best(ModNeeds x) {
        return x.builds.isEmpty() ? "-" : String.join(" ", x.builds.get(x.best)) + (x.guess ? "?" : "");
    }

    private File fabric(String name, String mc) throws Exception {
        return zip(name, "fabric.mod.json={`schemaVersion`:1,`id`:`a`,`version`:`1.20.1`" + (mc == null ? "" : ",`depends`:{`minecraft`:`" + mc + "`}") + "}");
    }

    @Test
    public void versionFromTheJar() throws Exception {
        ModNeeds x = pick(null, fabric("a.jar", "~1.21"));
        assertEquals("fabric 1.21.1", best(x));
        assertEquals("1.21.11, 1.21.1, 1.21", 3, x.builds.size());
        assertEquals("версія збірки, на яку відпустили", "fabric 1.21.11", best(pick("1.21.11", fabric("a.jar", "~1.21"))));
        assertEquals("версії, якої лаунчер не має", "-", best(pick(null, fabric("a.jar", "1.14.4"))));
    }

    @Test
    public void versionFromTheName() throws Exception {
        assertEquals("fabric 1.19.2", best(pick(null, fabric("sodium-fabric-mc1.19.2-0.4.4.jar", null))));
        assertEquals("версія самого мода не версія гри", "fabric 1.21.1?", best(pick(null, fabric("a-1.20.1.jar", null))));
        assertEquals("умова мода важливіша за назву", "fabric 1.20.1", best(pick(null, fabric("a-1.19.2.jar", "1.20.1"))));
    }

    @Test
    public void oldForge() throws Exception {
        File old = zip("x.jar", "mcmod.info=[{`modid`:`x`,`version`:`1`}]"), toml = zip("y.jar", "META-INF/mods.toml=modLoader=`javafml`\n[[mods]]\nmodId=`y`\n");
        ModNeeds x = pick(null, old);
        assertEquals("forge 1.12.2?", best(x));
        assertEquals("лише до 1.13", 2, x.builds.size());
        x = pick(null, toml);
        assertEquals("forge 1.20.1?", best(x));
        assertEquals(4, x.builds.size());
        assertEquals(FileKind.Fit.GAME, FileKind.fit(ModInfo.of(old), new String[]{"forge"}, "1.20.1"));
        assertEquals(FileKind.Fit.OK, FileKind.fit(ModInfo.of(old), new String[]{"forge"}, "1.12.2"));
        assertEquals(FileKind.Fit.GAME, FileKind.fit(ModInfo.of(toml), new String[]{"forge"}, "1.12.2"));
    }

    @Test
    public void severalMods() throws Exception {
        assertEquals("спільна версія", "fabric 1.20.1", best(pick(null, fabric("a.jar", ">=1.20 <=1.21.1"), fabric("b.jar", "1.20.1"))));
        assertNull("усі разом", pick(null, fabric("a.jar", "1.20.1"), fabric("b.jar", "1.20.1")).parts);
        assertEquals("файл без опису нікому не заважає", "fabric 1.20.1", best(pick(null, fabric("a.jar", "1.20.1"), zip("lib.jar", "a/B.class="))));
    }

    /** 30.12.2026 (гаммер: «а якшо він виділить 20 модів на різні версії та лоадери»). */
    @Test
    public void modsForDifferentBuilds() throws Exception {
        File forge = zip("y.jar", "META-INF/mods.toml=[[mods]]\nmodId=`y`\n[[dependencies.y]]\nmodId=`minecraft`\nversionRange=`[1.20.1]`\n");
        ModNeeds x = pick(null, forge, fabric("a.jar", "1.21.1"), fabric("b.jar", "1.19.2"), fabric("c.jar", "~1.21"), zip("lib.jar", "a/B.class="));
        assertEquals("найбільше модів", "fabric 1.21.1", best(x));
        assertEquals(new java.util.TreeSet<Integer>(Arrays.asList(1, 3, 4)), x.parts.get(0));
        assertEquals("1.21.11 лише для одного з тих самих модів, зайвий вибір", 3, x.builds.size());
        assertEquals("fabric 1.19.2", String.join(" ", x.builds.get(1)));
        assertEquals("forge 1.20.1", String.join(" ", x.builds.get(2)));
        assertEquals("жоден лаунчеру не відомий", "-", best(pick(null, fabric("a.jar", "1.14.4"), fabric("b.jar", "1.13"))));
    }

    @Test
    public void fromTheSite() {
        ModNeeds.Site s = new ModNeeds.Site();
        s.loaders.addAll(Arrays.asList("neoforge", "forge", "datapack"));
        s.games.addAll(Arrays.asList("1.20.1", "1.20.4", "24w14a"));
        ModNeeds x = ModNeeds.choose(Collections.singletonList(ModNeeds.bySite(s, VERSIONS)), POPULAR, null, false);
        assertEquals("neoforge 1.20.4", best(x));
        assertEquals(2, x.builds.size());
        assertEquals("forge 1.20.1", best(ModNeeds.choose(Collections.singletonList(ModNeeds.bySite(s, VERSIONS)), POPULAR, "1.20.1", false)));
    }
}
