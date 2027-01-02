package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 01.01.2027, тікет #803: Ice and Fire 1.9.1 для 1.12.2 без LLibrary. Раніше лаунчер показував лише назву класу. */
public class Ticket803Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static File jar(File dir, String name, String... entries) throws Exception {
        File f = new File(dir, name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (int k = 0; k < entries.length; k += 2) {
                z.putNextEntry(new ZipEntry(entries[k]));
                z.write(entries[k + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return f;
    }

    @Test
    public void namesTheLibrary() throws Exception {
        Instance i = new Instance();
        i.setName("forge-1.12.2");
        i.setDir(tmp.newFolder("b"));
        File mods = new File(i.getDir(), "minecraft/mods");
        Files.createDirectories(mods.toPath());
        File ice = jar(mods, "iceandfire-1.9.1-1.12.2.jar",
                "mcmod.info", "[{\"modid\": \"iceandfire\", \"name\": \"Ice and Fire\", \"version\": \"1.9.1\"}]",
                "com/github/alexthe666/iceandfire/patcher/IceAndFireRuntimePatcher.class", "x",
                "com/github/alexthe666/iceandfire/IceAndFire.class", "Lnet/minecraftforge/fml/common/Mod; required-after:llibrary@[1.7.9,)");
        jar(mods, "aether.jar", "mcmod.info", "[{\"modid\": \"aether\", \"name\": \"Aether\"}]",
                "a/Aether.class", "Lnet/minecraftforge/fml/common/Mod; required-after:other@[1,)");
        String log = "[main/INFO] [STDERR]: java.lang.NoClassDefFoundError: com/github/alexthe666/iceandfire/patcher/IceAndFireRuntimePatcher\n"
                + "[main/INFO] [STDERR]: Caused by: java.lang.NoClassDefFoundError: net/ilexiconn/llibrary/server/asm/RuntimePatcher\n";
        CrashAnalyzer.Diagnosis was = new CrashAnalyzer.Diagnosis("corrupt", CrashAnalyzer.Action.NONE, null, null);
        CrashAnalyzer.Diagnosis d = RareCauses.proven(i, was, log, null);
        assertNotNull(d);
        assertEquals("missingDep", d.key);
        assertEquals("llibrary", d.depId);
        assertEquals("Ice and Fire → llibrary", d.detail);
        assertEquals(ice.getName(), d.modFile.getName());

        jar(mods, "llibrary-1.7.20-1.12.2.jar", "mcmod.info", "[{\"modid\": \"llibrary\", \"name\": \"LLibrary\"}]");
        assertNull("бібліотека на місці: причина інша", RareCauses.legacyDep(i, was, log));
    }
}
