package com.gummer.launcher.install;

import com.gummer.launcher.util.Uninstall;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: підготовка NeoForge не переписує готові файли (і не валить запущену гру). */
public class PreparedLoaderTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File put(File dir, String name, String text) throws Exception {
        dir.mkdirs();
        File f = new File(dir, name);
        Files.write(f.toPath(), text.getBytes("UTF-8"));
        return f;
    }

    @Test
    public void skipsOnlyWhileEveryFileIsTheSame() throws Exception {
        File libs = tmp.newFolder("libraries"), temp = tmp.newFolder("temp");
        File in = put(libs, "slim.txt", "slim"), out = new File(libs, "srg.txt");
        File patch = put(new File(temp, "1"), "patch.lzma", "patch");
        List<String> args = Arrays.asList("--input", in.getPath(), "--output", out.getPath(), "--apply", patch.getPath());

        PreparedLoader p = new PreparedLoader(libs, temp, "tool:1", args);
        assertFalse(p.ready());
        put(libs, "srg.txt", "srg");
        p.save();
        assertTrue(p.ready());

        // тимчасова тека щоразу інша, вміст той самий
        File again = put(new File(temp, "2"), "patch.lzma", "patch");
        List<String> next = Arrays.asList("--input", in.getPath(), "--output", out.getPath(), "--apply", again.getPath());
        assertTrue(new PreparedLoader(libs, temp, "tool:1", next).ready());

        // інша латка, інший інструмент, зіпсований чи стертий файл: виконувати
        put(new File(temp, "2"), "patch.lzma", "other");
        assertFalse(new PreparedLoader(libs, temp, "tool:1", next).ready());
        assertFalse(new PreparedLoader(libs, temp, "tool:2", args).ready());
        put(libs, "srg.txt", "broken");
        assertFalse(p.ready());
        put(libs, "srg.txt", "srg");
        assertTrue(p.ready());
        assertTrue(out.renameTo(new File(libs, "moved.txt")));
        assertFalse(p.ready());
    }

    @Test
    public void keepsFilesUnderRunningGame() throws Exception {
        File libs = tmp.newFolder("libraries"), temp = tmp.newFolder("temp");
        File in = put(libs, "slim.txt", "slim"), out = new File(libs, "srg.txt");
        PreparedLoader p = new PreparedLoader(libs, temp, "tool:1", Arrays.asList(in.getPath(), out.getPath()));
        Uninstall.RUNNING_GAMES.incrementAndGet();
        try {
            assertFalse(p.busy());
            put(libs, "srg.txt", "srg");
            assertTrue(p.busy());
            PreparedLoader jar = new PreparedLoader(libs, temp, "tool:1", Arrays.asList(put(libs, "bad.jar", "not a zip").getPath()));
            assertFalse(jar.busy());
        } finally {
            Uninstall.RUNNING_GAMES.decrementAndGet();
        }
        assertFalse(p.busy());
    }
}
