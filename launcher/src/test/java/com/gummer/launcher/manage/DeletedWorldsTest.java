/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.util.RecycleBin;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.LauncherUtils;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.util.ArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 28.12.2026: світи видаленої збірки. Тести йдуть на Java 8, де {@code moveToTrash} немає, тож тут перевіряється шлях
 * «кошика немає» (тека deleted-worlds); справжній кошик перевіряє проба «кошик і світи 28.12» на новішій Java.
 */
public class DeletedWorldsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static File world(File content, String name) throws IOException {
        File w = new File(content, "saves/" + name);
        w.mkdirs();
        Files.write(new File(w, "level.dat").toPath(), name.getBytes(StandardCharsets.UTF_8));
        return w;
    }

    private static boolean junction(File link, File target) throws Exception {
        if (File.separatorChar == '/') {
            Files.createSymbolicLink(link.toPath(), target.toPath());
            return true;
        }
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.getPath(), target.getPath()).redirectErrorStream(true).start();
        p.getOutputStream().close();
        while (p.getInputStream().read() >= 0) ;
        return p.waitFor() == 0;
    }

    @Test
    public void worldsAreKeptAndNamesDoNotClash() throws Exception {
        Assume.assumeTrue("лише Java без кошика", System.getProperty("java.version").startsWith("1.8"));
        File content = tmp.newFolder("minecraft"), kept = new File(tmp.getRoot(), "deleted-worlds");
        world(content, "Світ");
        new File(content, "saves/empty").mkdirs();
        File dir = DeletedWorlds.save(content, kept, "Моя: збірка?");
        assertEquals("Моя_ збірка_", dir.getName());
        assertTrue(new File(dir, "Світ/level.dat").isFile());
        assertFalse(new File(content, "saves/Світ").exists());
        world(content, "Світ");
        DeletedWorlds.save(content, kept, "Моя: збірка?");
        assertTrue(new File(dir, "Світ (2)/level.dat").isFile());
        assertTrue(DeletedWorlds.of(content).isEmpty());
    }

    @Test
    public void openWorldStopsEverything() throws Exception {
        File content = tmp.newFolder("minecraft"), kept = new File(tmp.getRoot(), "deleted-worlds");
        File a = world(content, "A"), b = world(content, "B");
        try (RandomAccessFile lock = new RandomAccessFile(new File(b, "session.lock"), "rw"); FileLock l = lock.getChannel().lock()) {
            assertNotNull(l);
            DeletedWorlds.save(content, kept, "x");
            fail();
        } catch (LauncherException e) {
            assertTrue(a.exists() && b.exists());
        }
    }

    /** Тека-посилання: видалення збірки прибирає посилання, а не світи чи моди за ним. */
    @Test
    public void linksAreRemovedNotFollowed() throws Exception {
        File inst = tmp.newFolder("inst"), real = tmp.newFolder("real");
        world(real, "Чужий");
        new File(inst, "minecraft").mkdirs();
        Assume.assumeTrue(junction(new File(inst, "minecraft/saves"), new File(real, "saves")));
        assertTrue(DeletedWorlds.of(new File(inst, "minecraft")).isEmpty());
        ArrayList<File> failures = new ArrayList<File>();
        LauncherUtils.interruptibleDelete(inst, failures);
        assertTrue(failures.isEmpty());
        assertFalse(inst.exists());
        assertTrue(new File(real, "saves/Чужий/level.dat").isFile());
    }

    /** Імпорт: винесені на інше місце resourcepacks копіюються, а не зникають. */
    @Test
    public void importFollowsSharedFolders() throws Exception {
        File dir = tmp.newFolder("X"), shared = tmp.newFolder("shared"), to = tmp.newFolder("instances");
        Files.write(new File(shared, "pack.zip").toPath(), new byte[]{1, 2, 3});
        Files.write(new File(dir, "instance.json").toPath(), "{\"name\":\"X\",\"runtime\":{\"minecraft\":\"1.20.1\"}}".getBytes(StandardCharsets.UTF_8));
        Assume.assumeTrue(junction(new File(dir, "resourcepacks"), shared));
        LauncherImport.Found f = LauncherImport.detectOne(dir);
        assertEquals(3, LauncherImport.size(f, true));
        String name = new LauncherImport().importInto(to, f, true);
        assertTrue(new File(to, name + "/minecraft/resourcepacks/pack.zip").isFile());
        assertTrue(new File(shared, "pack.zip").isFile());
    }

    @Test
    public void tooBigForTheRecycleBin() {
        Assume.assumeTrue(File.separatorChar == (char) 92);
        assertFalse(RecycleBin.fits(tmp.getRoot(), Long.MAX_VALUE));
        assertFalse(RecycleBin.fits(new File("//no-such-host/share/x"), 1));
    }
}
