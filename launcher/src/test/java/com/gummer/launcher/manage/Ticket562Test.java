package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 21.12.2026, тікет #562: дві версії AmbientSounds, гра працює, а «Помічник» питав перед кожним запуском. */
public class Ticket562Test {

    private static void mod(Instance i, String file, String id, String version) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(InstanceMods.modsDir(i), file)))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{'schemaVersion':1,'id':'" + id + "','name':'" + id + "','version':'" + version + "'}").replace((char) 39, (char) 34).getBytes("UTF-8"));
            z.closeEntry();
        }
    }

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-562").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("fabric-1.20.1");
        i.setDir(dir);
        mod(i, "ambient-6.4.0.jar", "ambientsounds", "6.4.0");
        mod(i, "ambient-6.4.1.jar", "ambientsounds", "6.4.1");
        return i;
    }

    @Test
    public void playChoiceIsRemembered() throws Exception {
        Instance i = build();
        List<String> keys = BuildDoctor.keysBeforeLaunch(null, i);
        assertEquals(keys.toString(), 1, keys.size());
        assertFalse(HelperSeen.accepted(i, keys));
        HelperSeen.accept(i, keys);
        assertTrue(HelperSeen.accepted(i, BuildDoctor.keysBeforeLaunch(null, i)));
        // значок і «Помічник» проблему показують далі
        assertEquals(1, BuildDoctor.fixableBeforeLaunch(null, i));
    }

    @Test
    public void newProblemAsksAgain() throws Exception {
        Instance i = build();
        HelperSeen.accept(i, BuildDoctor.keysBeforeLaunch(null, i));
        mod(i, "jade-1.jar", "jade", "1.0.0");
        mod(i, "jade-2.jar", "jade", "2.0.0");
        assertFalse(HelperSeen.accepted(i, BuildDoctor.keysBeforeLaunch(null, i)));
    }

    @Test
    public void crashAsksAgain() throws Exception {
        Instance i = build();
        List<String> keys = BuildDoctor.keysBeforeLaunch(null, i);
        HelperSeen.accept(i, keys);
        BuildDoctor.gameEnded(i, System.currentTimeMillis(), 1, "unknown");
        assertFalse(HelperSeen.accepted(i, keys));
        BuildDoctor.gameEnded(i, System.currentTimeMillis(), 0, null);
        assertTrue(HelperSeen.accepted(i, keys));
    }

    @Test
    public void nothingFoundIsNeverAccepted() throws Exception {
        Instance i = build();
        HelperSeen.accept(i, java.util.Collections.<String>emptyList());
        assertFalse(HelperSeen.accepted(i, java.util.Collections.<String>emptyList()));
        assertFalse(HelperSeen.accepted(i, BuildDoctor.keysBeforeLaunch(null, i)));
    }

    /** Старий jar тримає гра: лишається лише він, без другої версії поруч. */
    @Test
    public void lockedOldVersionLeavesNoSecondCopy() throws Exception {
        Assume.assumeTrue(System.getProperty("os.name", "").toLowerCase().contains("win"));
        Instance i = build();
        File old = new File(InstanceMods.modsDir(i), "ambient-6.4.0.jar"), fresh = new File(InstanceMods.modsDir(i), "ambient-6.4.1.jar");
        try (java.io.RandomAccessFile hold = new java.io.RandomAccessFile(old, "rw")) {
            ModRollback.replace(old, fresh, "6.4.0", "x");
            fail("the old jar is in use");
        } catch (IOException expected) {
            // так і має бути
        }
        assertTrue(old.isFile());
        assertFalse(fresh.isFile());
        mod(i, "ambient-6.4.1.jar", "ambientsounds", "6.4.1");
        ModRollback.replace(old, fresh, "6.4.0", "x");
        assertFalse(old.isFile());
        assertTrue(fresh.isFile());
    }
}
