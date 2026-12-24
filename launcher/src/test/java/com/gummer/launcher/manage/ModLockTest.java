package com.gummer.launcher.manage;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: «Не оновлювати цей мод». */
public class ModLockTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ModLock.Asker real = ModLock.asker;

    @After
    public void back() {
        ModLock.asker = real;
    }

    private File mod(File dir, String file, String id, String version) throws Exception {
        dir.mkdirs();
        File f = new File(dir, file);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{'schemaVersion':1,'id':'" + id + "','name':'" + id + "','version':'" + version + "'}").replace((char) 39, (char) 34).getBytes("UTF-8"));
            z.closeEntry();
        }
        return f;
    }

    @Test
    public void lockAndUnlock() throws Exception {
        File dir = new File(tmp.getRoot(), "mods");
        File a = mod(dir, "a-1.jar", "a", "1"), b = mod(dir, "b-1.jar", "b", "1");
        assertFalse(ModLock.locked(a));
        ModLock.set(a, true);
        assertTrue(ModLock.locked(a));
        assertFalse(ModLock.locked(b));
        assertEquals(Collections.singletonList(b), ModLock.open(Arrays.asList(a, b)));
        assertTrue("turned off is still locked", ModLock.locked(mod(dir, "a-1.jar.disabled", "a", "1")));
        assertTrue("another file of the same mod", ModLock.locked(mod(dir, "a-2.jar", "a", "2")));
        ModLock.set(a, false);
        assertFalse(ModLock.locked(a));
        assertFalse(ModLock.locked(new File(dir, "a-2.jar")));
    }

    @Test
    public void lockLivesInTheBuild() throws Exception {
        File one = new File(tmp.getRoot(), "one/mods"), two = new File(tmp.getRoot(), "two/mods");
        ModLock.set(mod(one, "a.jar", "a", "1"), true);
        assertTrue(new File(tmp.getRoot(), "one/.gummer/mod-locks.json").isFile());
        assertFalse(ModLock.locked(mod(two, "a.jar", "a", "1")));
    }

    @Test
    public void jarWithoutIdFollowsTheFile() throws Exception {
        File dir = new File(tmp.getRoot(), "mods");
        dir.mkdirs();
        File a = new File(dir, "odd-1.jar"), other = new File(dir, "else.jar");
        for (File f : new File[]{a, other}) {
            try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
                z.putNextEntry(new ZipEntry("x.txt"));
                z.closeEntry();
            }
        }
        ModLock.set(a, true);
        assertFalse("no id is not the same id", ModLock.locked(other));
        ModLock.renamed(dir, "odd-1.jar", "odd-2.jar");
        assertTrue(a.renameTo(new File(dir, "odd-2.jar")));
        assertTrue(ModLock.locked(new File(dir, "odd-2.jar")));
    }

    @Test
    public void rollbackByThePlayerLocks() throws Exception {
        for (boolean lock : new boolean[]{true, false}) {
            File dir = new File(tmp.getRoot(), lock + "/mods");
            File old = mod(dir, "a-1.jar", "a", "1"), fresh = new File(dir, "a-2.jar");
            assertTrue(ModRollback.keep(old, "a-2.jar", "1", null));
            mod(dir, "a-2.jar", "a", "2");
            ModRollback.Entry e = ModRollback.recentFor(fresh);
            ModRollback.Plan p = new ModRollback.Plan();
            p.entries.add(e);
            assertEquals(1, ModRollback.rollback(p, lock).size());
            assertTrue(old.isFile());
            assertEquals("the whole batch goes back without locks", lock, ModLock.locked(old));
            ModLock.forget(old);
            assertFalse(ModLock.locked(old));
        }
    }

    @Test
    public void fixAsksOncePerFix() throws Exception {
        File dir = new File(tmp.getRoot(), "mods");
        File a = mod(dir, "a-1.jar", "a", "1"), b = mod(dir, "b-1.jar", "b", "1");
        ModLock.set(a, true);
        final List<String> asked = new ArrayList<String>();
        final boolean[] answer = {false};
        ModLock.asker = (mod, version) -> {
            asked.add(mod + " " + version);
            return answer[0];
        };
        assertTrue("not locked: nothing to ask", ModLock.allow(b));
        try (ModLock.Talk t = ModLock.talk()) {
            assertFalse(ModLock.allow(a));
            try (ModLock.Talk inner = ModLock.talk()) {
                assertFalse(ModLock.allow(a));
            }
            assertFalse(ModLock.allow(a));
        }
        assertEquals(Collections.singletonList("a 1"), asked);
        answer[0] = true;
        assertTrue("the next fix asks again", ModLock.allow(a));
        assertEquals(2, asked.size());
        assertTrue("the lock stays after a fix", ModLock.locked(a));
    }
}
