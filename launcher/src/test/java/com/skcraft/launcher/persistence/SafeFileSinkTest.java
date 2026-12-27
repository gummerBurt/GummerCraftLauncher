package com.skcraft.launcher.persistence;

import com.skcraft.launcher.Configuration;
import com.skcraft.launcher.auth.AccountList;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 27.12.2026: налаштування і збірки переживають вимкнення ПК посеред запису. */
public class SafeFileSinkTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private File dir;

    @Before
    public void open() {
        dir = folder.getRoot();
    }

    private File saved(int... memory) throws IOException {
        File f = new File(dir, "sub/config.json");
        Configuration c = Persistence.load(f, Configuration.class);
        for (int m : memory) {
            c.setMaxMemory(m);
            Persistence.commit(c);
        }
        return f;
    }

    private static int read(File f) {
        return Persistence.load(f, Configuration.class).getMaxMemory();
    }

    @Test
    public void damagedFileFallsBackToThePreviousOne() throws IOException {
        File f = saved(5000, 6000);
        assertEquals(6000, read(f));
        byte[] good = Files.readAllBytes(f.toPath());
        for (byte[] bad : new byte[][]{new byte[0], new byte[good.length], java.util.Arrays.copyOf(good, good.length / 2)}) {
            Files.write(f.toPath(), bad);
            assertEquals(5000, read(f));
        }
    }

    @Test
    public void zeroedFileDoesNotReplaceTheGoodCopy() throws IOException {
        File f = saved(5000, 6000);
        Files.write(f.toPath(), new byte[300]);
        Configuration c = Persistence.load(f, Configuration.class);
        c.setMaxMemory(7000);
        Persistence.commit(c);
        assertEquals(7000, read(f));
        Files.write(f.toPath(), new byte[300]);
        assertEquals(5000, read(f));
    }

    @Test
    public void removedFileStaysRemoved() throws IOException {
        File f = saved(5000, 6000);
        assertTrue(f.delete());
        assertNotEquals(5000, read(f));
    }

    @Test
    public void leavesNoTemporaryFile() throws IOException {
        File f = saved(5000, 6000);
        assertArrayEquals(new String[]{"config.json", "config.json.bak"}, sorted(f.getParentFile()));
    }

    @Test
    public void accountsKeepNoCopy() throws IOException {
        File f = new File(dir, "accounts.dat");
        AccountList a = Persistence.load(f, AccountList.class);
        Persistence.commit(a);
        Persistence.commit(a);
        assertArrayEquals(new String[]{"accounts.dat"}, sorted(dir));
    }

    private static String[] sorted(File d) {
        String[] n = d.list();
        java.util.Arrays.sort(n);
        return n;
    }
}
