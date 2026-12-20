package com.gummer.launcher.manage;

import com.gummer.launcher.crash.CrashAnalyzer;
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
import static org.junit.Assert.assertTrue;

/** 15.12.2026, тікет #434: два вильоти поспіль, другий (TaCZ) лаунчер не записав, бо був закритий. */
public class LastCrashTest {

    private static final long START = 1_800_000_000_000L;
    private static final long ENDED = START + 400_000;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File put(File f, String text, long at) throws Exception {
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        assertTrue(f.setLastModified(at));
        return f;
    }

    private Instance build() throws Exception {
        File dir = tmp.newFolder("pack"), game = new File(dir, "minecraft");
        File jar = new File(game, "mods/tacz-neoforge-1.21.1-1.1.6-hotfix-r4.jar");
        assertTrue(jar.getParentFile().mkdirs());
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            z.write("modLoader=\"javafml\"\n[[mods]]\nmodId=\"tacz\"\nversion=\"1.1.6\"\ndisplayName=\"TaCZ\"\n".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("com/tacz/guns/event/SyncedEntityDataEvent.class"));
            z.closeEntry();
        }
        put(new File(game, BuildDoctor.LAST_CRASH), "{\"started\":" + START + ",\"ended\":" + ENDED + ",\"exit\":1,\"key\":\"driver\"}", ENDED);
        put(new File(game, "hs_err_pid5588.log"), "#\n# A fatal error has been detected by the Java Runtime Environment:\n#\n"
                + "#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffbbac23a76, pid=5588, tid=6096\n#\n"
                + "# Problematic frame:\n# C  [ig75icd64.dll+0x1a3a76]\n#\n", ENDED - 2_000);
        Instance i = new Instance();
        i.setName("mrpack-tacz");
        i.setDir(dir);
        return i;
    }

    @Test
    public void recordedCrashStaysWhenThereIsNoNewer() throws Exception {
        CrashAnalyzer.Diagnosis d = BuildDoctor.lastCrash(build());
        assertNotNull(d);
        assertEquals("driver", d.key);
    }

    @Test
    public void newerReportWins() throws Exception {
        Instance i = build();
        tacz(i);
        CrashAnalyzer.Diagnosis d = BuildDoctor.lastCrash(i);
        assertNotNull(d);
        assertEquals("tacz-neoforge-1.21.1-1.1.6-hotfix-r4.jar", d.modFile != null ? d.modFile.getName() : d.key + " " + d.detail);
    }

    /** Тікети #437, #438: гравець вимкнув TaCZ, і помічник писав «причину визначити не вдалося». */
    @Test
    public void disabledCulpritIsNotRepeated() throws Exception {
        Instance i = build();
        tacz(i);
        File jar = new File(i.getContentDir(), "mods/tacz-neoforge-1.21.1-1.1.6-hotfix-r4.jar");
        assertTrue(jar.renameTo(new File(jar.getPath() + ".disabled")));
        CrashAnalyzer.Diagnosis d = BuildDoctor.lastCrash(i);
        assertEquals(null, d == null ? null : d.key);
    }

    private void tacz(Instance i) throws Exception {
        put(new File(i.getContentDir(), "crash-reports/crash-2026-12-15_14.44.08-server.txt"), "---- Minecraft Crash Report ----\n\n"
                + "Time: 2026-12-15 14:44:08\nDescription: Exception in server tick loop\n\n"
                + "java.util.ConcurrentModificationException: null\n"
                + "\tat java.base/java.util.ArrayList$Itr.checkForComodification(Unknown Source) ~[?:?] {}\n"
                + "\tat TRANSFORMER/tacz@1.1.6-hotfix-r4/com.tacz.guns.event.SyncedEntityDataEvent.onServerTick(SyncedEntityDataEvent.java:87)"
                + " ~[tacz-neoforge-1.21.1-1.1.6-hotfix-r4.jar%23306!/:?] {re:classloading}\n"
                + "\tat MC-BOOTSTRAP/net.neoforged.bus/net.neoforged.bus.EventBus.post(EventBus.java:360) ~[bus-8.0.5.jar%23110!/:?] {}\n",
                ENDED + 700_000);
    }
}
