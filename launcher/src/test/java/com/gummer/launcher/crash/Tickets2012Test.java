package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 20.12.2026: тікет #551 (Day of the Dead на Forge 47.2.17, «Module hordes reads more than one module named
 * com.electronwill.nightconfig.toml»). Названий модуль hordes не винний: другу копію night-config несе CorgiLib 4.0.2.0
 * у META-INF/jars. Вікно вильоту має назвати CorgiLib з кнопкою «Вимкнути», а не «причину не визначено».
 */
public class Tickets2012Test {

    private static byte[] jar(String... entries) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (String e : entries) {
                z.putNextEntry(new ZipEntry(e));
                z.write(new byte[]{1});
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    @Test
    public void ticket551() throws Exception {
        File dir = Files.createTempDirectory("gc-2012").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        Instance i = new Instance();
        i.setName("mrpack-day-of-the-dead-zombie-apocalypse");
        i.setDir(dir);
        Files.write(new File(mods, "The-Hordes-1.20.1-1.5.4.jar").toPath(), jar("net/smileycorp/hordes/Hordes.class",
                "META-INF/jarjar/mixinextras-forge-0.3.5.jar"));
        byte[] toml = jar("com/electronwill/nightconfig/toml/TomlFormat.class");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, "corgilib-forge-1.20.1-4.0.2.0.jar")))) {
            z.putNextEntry(new ZipEntry("corgitaco/corgilib/CorgiLib.class"));
            z.write(new byte[]{1});
            z.closeEntry();
            z.putNextEntry(new ZipEntry("META-INF/jars/toml-3.6.7.jar"));
            z.write(toml);
            z.closeEntry();
        }
        String log = "[22:31:28] [main/INFO] [gg.es.lo.st.ut.KFFMerger/]: Generating jar with updated Kotlin\n"
                + "Exception in thread \"main\" java.lang.module.ResolutionException: Module hordes reads more than one module named com.electronwill.nightconfig.toml\n"
                + "\tat java.base/java.lang.module.Resolver.resolveFail(Unknown Source)\n"
                + "\tat MC-BOOTSTRAP/cpw.mods.modlauncher@10.0.9/cpw.mods.modlauncher.ModuleLayerHandler.buildLayer(ModuleLayerHandler.java:75)\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertNotNull(d);
        System.out.println("ticket551: key=" + d.key + " detail=" + d.detail + " mod=" + d.modName + " file=" + d.modFile + " action=" + d.action);
        assertEquals("libTwice", d.key);
        assertEquals("com.electronwill.nightconfig.toml", d.detail);
        assertNotNull(d.modFile);
        assertTrue(d.modFile.getName(), d.modFile.getName().startsWith("corgilib"));
    }
}
