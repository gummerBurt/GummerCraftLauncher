package com.gummer.launcher.horizon;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026, тікет #430: стара тека збірки Horizon не видаляється (OneDrive, антивірус). */
public class HorizonPlaceTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void readOnlyOldBuildIsReplaced() throws IOException {
        File dir = new File(tmp.getRoot(), "b"), part = new File(tmp.getRoot(), "b.part");
        File old = new File(dir, "crates/src/old.rs");
        write(old, "old");
        old.setWritable(false);
        write(new File(part, "x/horizon-client.exe"), "new");
        Horizon.place(part, dir);
        assertEquals("new", read(new File(dir, "x/horizon-client.exe")));
        assertFalse(part.exists());
    }

    @Test
    public void busyFileInOldBuildDoesNotStopTheNewOne() throws IOException {
        File dir = new File(tmp.getRoot(), "c"), part = new File(tmp.getRoot(), "c.part");
        File busy = new File(dir, "crates/busy.rs");
        write(busy, "old");
        write(new File(part, "x/horizon-client.exe"), "new");
        // RandomAccessFile у Java на Windows тримає файл без дозволу на видалення
        try (RandomAccessFile hold = new RandomAccessFile(busy, "rw")) {
            Horizon.place(part, dir);
            assertEquals("new", read(new File(dir, "x/horizon-client.exe")));
        }
    }

    @Test
    public void completeNeedsMarkAndPrograms() throws IOException {
        String sha = "ab";
        File dir = new File(tmp.getRoot(), "d");
        boolean win = System.getProperty("os.name").startsWith("Windows");
        for (String n : new String[]{"horizon-client", "horizon-prepare"}) write(new File(dir, "x/" + n + (win ? ".exe" : "")), "1");
        assertFalse(Horizon.complete(dir, sha));
        write(new File(dir, Horizon.COMPLETE), sha);
        assertTrue(Horizon.complete(dir, sha));
        assertFalse(Horizon.complete(dir, "cd"));
    }
}
