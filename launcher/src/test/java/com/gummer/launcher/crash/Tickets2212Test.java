package com.gummer.launcher.crash;

import com.gummer.launcher.manage.DepFetch;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 22.12.2026, тікети #578 і #579. */
public class Tickets2212Test {
    private static File jar(File dir, String name, String entry, String text) throws Exception {
        File f = new File(dir, name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(text.getBytes(StandardCharsets.ISO_8859_1));
            z.closeEntry();
        }
        return f;
    }

    /** #578: Controlling для 1.12.2 Searchables не вимагає, хай CurseForge і записав його обов'язковим. */
    @Test
    public void ticket578() throws Exception {
        File dir = Files.createTempDirectory("gc-578").toFile();
        String[] forge = {"forge"};
        File mod = jar(dir, "Controlling.jar", "a/Controlling.class", "xx Lnet/minecraftforge/fml/common/Mod; modid controlling");
        assertTrue(DepFetch.satisfied(mod, dir, forge, "1.12.2"));
        File needs = jar(dir, "Ambient.jar", "a/Ambient.class", "xx Lnet/minecraftforge/fml/common/Mod; dependencies required-after:creativecore");
        assertFalse(DepFetch.satisfied(needs, dir, forge, "1.12.2"));
        // без класу мода нічого не знаємо, і для новішої гри правило інше
        assertFalse(DepFetch.satisfied(jar(dir, "lib.jar", "a/B.class", "nothing"), dir, forge, "1.12.2"));
        assertFalse(DepFetch.satisfied(mod, dir, forge, "1.20.1"));
    }

    /** #579: останній рядок гри о 13:37:06, закрито о 13:37:09: вона ще завантажувалась. */
    @Test
    public void ticket579() {
        String head = "# GummerCraft Launcher: game console, exit code -805306369, 2026-12-22 13:37:09\n";
        String log = "[13:36:40] [Render thread/INFO]: Created: 512x256x4 atlas\n[13:37:06] [Render thread/WARN]: Shader spherify\n";
        assertTrue(CrashAnalyzer.stillLoading(log, head, 0));
        assertFalse(CrashAnalyzer.stillLoading(log, head.replace("13:37:09", "13:41:09"), 0));
        assertTrue(CrashAnalyzer.stillLoading("[22Dec2026 23:59:58.123] [main/INFO]: x\n", head.replace("13:37:09", "00:00:04"), 0));
        assertFalse(CrashAnalyzer.stillLoading("no time here", head, 0));
        assertFalse(CrashAnalyzer.stillLoading(null, head, 0));
    }
}
