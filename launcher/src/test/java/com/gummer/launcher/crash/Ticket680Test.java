/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 25.12.2026 (тікет #680): Better Shulkers 2.0.0 для Forge 26.1 вимагає файла міксинів, якого в jar немає. */
public class Ticket680Test {
    private static final String LOG = "org.spongepowered.asm.launch.MixinInitialisationError: Error initialising mixin config bettershulkers.mixins.vanilla.json\n"
            + "Caused by: java.lang.IllegalArgumentException: The specified resource 'bettershulkers.mixins.vanilla.json' was invalid or could not be read\n";

    private static File mod(File mods, String name, String asks, String... files) throws IOException {
        File jar = new File(mods, name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            z.write(("Manifest-Version: 1.0\r\nMixinConfigs: " + asks + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            for (String f : files) {
                z.putNextEntry(new ZipEntry(f));
                z.write("{}".getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return jar;
    }

    @Test
    public void modWithoutItsMixinFile() throws Exception {
        File dir = Files.createTempDirectory("gc-680").toFile();
        File mods = new File(dir, "minecraft/mods");
        mods.mkdirs();
        Instance i = new Instance();
        i.setName("forge-26.1");
        i.setDir(dir);
        mod(mods, "whole.jar", "bettershulkers.mixins.vanilla.json", "bettershulkers.mixins.vanilla.json");
        mod(mods, "other.jar", "other.mixins.json");
        assertNull(CrashAnalyzer.mixinConfigLost(i, LOG, null));
        File bad = mod(mods, "bettershulkers-forge-2.0.0.jar", "a.json, bettershulkers.mixins.vanilla.json", "bettershulkers.mixins.json");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.mixinConfigLost(i, LOG, null);
        assertNotNull(d);
        assertEquals("modFileLost", d.key);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
        assertEquals(bad.getName(), d.modFile.getName());
        assertNull(CrashAnalyzer.mixinConfigLost(i, "Error initialising mixin config bettershulkers.mixins.vanilla.json", null));
    }
}
