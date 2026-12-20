/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import org.junit.Assume;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 16.12.2026 (тікет #453): чи завантажить збірка Horizon мод, без запуску гри. */
public class HorizonCompatTest {

    private static final String MODIFIERS = "ClientHost::modifiers#d153adabd43631d8", CLIP = "ClientHost::clipboard_text#bad9f96795f977f5";

    private static HorizonCompat.Needs wasm(String... calls) {
        HorizonCompat.Needs n = new HorizonCompat.Needs();
        n.wasm = true;
        n.calls.addAll(Arrays.asList(calls));
        return n;
    }

    @Test
    public void callsAreComparedByNameAndFingerprint() throws Exception {
        // короткі імена компілятор ріже: останні 16 знаків, потім перші 16 (справжній шматок nightly-2026-12-13)
        HorizonCompat.Table t = HorizonCompat.of("ClientHost::millis#02d256c4ed5af0c3" + MODIFIERS + CLIP
                + "\0" + "76eb174b45940e2dHost::on#76eb174" + "\0held-X<dyn Y<Z>, ()>::provide#fb1b98dd9c37528c\0");
        assertTrue(t.has(MODIFIERS));
        assertTrue(t.has("Host::on#76eb174b45940e2d"));
        assertTrue(t.has("held-X<dyn Y<Z>, ()>::provide#fb1b98dd9c37528c"));
        assertFalse(t.has("ClientHost::modifiers#d153adabd43631d9"));
        assertFalse(t.has("ClientHost::modifierz#0000adabd43631d8"));
        assertEquals(HorizonCompat.Works.YES, HorizonCompat.judge(t, wasm("host", MODIFIERS, CLIP)).works);
        assertEquals(HorizonCompat.Works.NO, HorizonCompat.judge(t, wasm(MODIFIERS, MODIFIERS, MODIFIERS, "Host::level#1111111111111111")).works);
        // не збігається майже нічого: це ми не прочитали збірку, а не мод поганий
        assertEquals(HorizonCompat.Works.UNKNOWN, HorizonCompat.judge(t, wasm(MODIFIERS, "Host::level#1111111111111111")).works);
        assertEquals(HorizonCompat.Works.UNKNOWN, HorizonCompat.judge(null, wasm(MODIFIERS)).works);
        assertEquals(HorizonCompat.Works.NO, HorizonCompat.judge(t, wasm("host")).works);
        assertEquals(HorizonCompat.Works.YES, HorizonCompat.judge(null, new HorizonCompat.Needs()).works);
    }

    @Test
    public void clipboardIsRefusedOnlyByBuildsThatSaySo() throws Exception {
        HorizonCompat.Table t = HorizonCompat.of(MODIFIERS + CLIP + "\0`, which wasm mods may no longer use: rebuild it\0");
        assertTrue(t.denies);
        assertEquals(HorizonCompat.Works.NO, HorizonCompat.judge(t, wasm(MODIFIERS, CLIP)).works);
        assertEquals(HorizonCompat.Works.YES, HorizonCompat.judge(t, wasm(MODIFIERS)).works);
    }

    @Test
    public void modsNamedInTheDescription() {
        Map<String, String> c = new TreeMap<String, String>();
        c.put("vastores", "Vast Ores");
        c.put("vastdepths", "Vast Depths");
        List<String> n = Arrays.asList("Arsenal", "Vast Adventures");
        assertEquals("", HorizonCompat.alsoNeeds("Graves. Requires the Gravestone native mod.", c, n, id -> false));
        assertEquals("", HorizonCompat.alsoNeeds("Backpacks. Needs the native mod.", c, n, id -> false));
        assertEquals("", HorizonCompat.alsoNeeds("Textos. Necesita el mod nativo Arsenal.", c, n, id -> false));
        assertEquals("", HorizonCompat.alsoNeeds("Star. Needs Vast Depths, Vast Ores and Vast Adventures.", c, n, id -> true));
        assertEquals("Vast Ores", HorizonCompat.alsoNeeds("Metals.\n- **Needs Vast Ores** (its hammer)", c, n, id -> false));
        assertEquals(null, HorizonCompat.alsoNeeds("Metals. Needs Vast Ores.", c, n, id -> true));
        assertEquals(null, HorizonCompat.alsoNeeds("On a server, the server needs the mod too. An idol needs fuel. Not carried, as it needs native code", c, n, id -> false));
    }

    private static void name(ByteArrayOutputStream out, String s) throws Exception {
        out.write(s.length());
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void importsOfAModule() throws Exception {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        s.write(4);
        name(s, "env"); name(s, "memory"); s.write(new byte[]{2, 3, 1, 2});
        name(s, "env"); name(s, "__memory_base"); s.write(new byte[]{3, 0x7f, 0});
        name(s, "horizon"); name(s, "host"); s.write(new byte[]{0, 5});
        name(s, "horizon"); name(s, MODIFIERS); s.write(new byte[]{0, 5});
        ByteArrayOutputStream w = new ByteArrayOutputStream();
        w.write(new byte[]{0, 'a', 's', 'm', 1, 0, 0, 0});
        w.write(new byte[]{0, 3, 1, 'x', 9});
        w.write(new byte[]{2, (byte) (s.size() & 0x7f | 0x80), (byte) (s.size() >> 7)});
        s.writeTo(w);
        List<String> calls = new ArrayList<String>();
        HorizonCompat.calls(new ByteArrayInputStream(w.toByteArray()), calls);
        assertEquals(Arrays.asList("host", MODIFIERS), calls);
    }

    /**
     * Весь справжній каталог проти справжньої збірки: лише руками, змінна середовища {@code HORIZON_COMPAT_BASE=<тека лаунчера>}
     * (тека лише читається, кеш у тимчасовій).
     */
    @Test
    public void realCatalog() throws Exception {
        String base = System.getenv("HORIZON_COMPAT_BASE");
        Assume.assumeTrue(base != null);
        File tmp = Files.createTempDirectory("hcompat").toFile();
        File from = new File(base, "horizon"), to = new File(tmp, "horizon");
        assertTrue(new File(to, "registry").mkdirs());
        for (File f : new File(from, "registry").listFiles()) if (f.isFile()) Files.copy(f.toPath(), new File(to, "registry/" + f.getName()).toPath());
        Files.copy(new File(from, "current.txt").toPath(), new File(to, "current.txt").toPath());
        String id = new String(Files.readAllBytes(new File(from, "current.txt").toPath()), StandardCharsets.UTF_8).trim().substring(0, 16);
        File build = new File(to, "builds/" + id);
        assertTrue(build.mkdirs());
        File src = new File(from, "builds/" + id);
        Files.copy(new File(src, "horizon-version.txt").toPath(), new File(build, "horizon-version.txt").toPath());
        for (String exe : new String[]{"horizon-client.exe", "horizon-prepare.exe"}) {
            Files.copy(new File(src, "horizon-windows-x64/" + exe).toPath(), new File(build, exe).toPath());
        }
        HorizonMods.Catalog c = HorizonMods.catalog(tmp, false);
        Map<String, String> out = new TreeMap<String, String>();
        long t0 = System.currentTimeMillis();
        for (HorizonMods.Project p : c.projects) {
            if (p.kind != HorizonMods.Kind.MOD) continue;
            HorizonCompat.Verdict v = HorizonCompat.catalog(tmp, new File(tmp, "game"), c, p, "26.3");
            out.put(p.id, v.works + (v.need != null ? " " + v.need : ""));
        }
        StringBuilder b = new StringBuilder("ms " + (System.currentTimeMillis() - t0) + "\n");
        for (Map.Entry<String, String> e : out.entrySet()) b.append(e.getKey()).append(" ").append(e.getValue()).append("\n");
        Files.write(new File(tmp, "result.txt").toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("RESULT " + tmp);
    }
}
