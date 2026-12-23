package com.gummer.launcher.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026, тікети #420, #422, #431: перезапуск через Провідник не ходить по колу. */
public class RedirectGuardTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void reopensOnceInAWhile() throws Exception {
        File mark = new File(tmp.getRoot(), "reopened.txt");
        long now = 1_800_000_000_000L;
        assertTrue(RedirectGuard.due(mark, now));
        Files.write(mark.toPath(), String.valueOf(now).getBytes(StandardCharsets.UTF_8));
        assertFalse(RedirectGuard.due(mark, now + 60_000));
        assertTrue(RedirectGuard.due(mark, now + 3600_000));
        Files.write(mark.toPath(), "junk".getBytes(StandardCharsets.UTF_8));
        assertFalse(RedirectGuard.due(mark, now));
    }

    /** 23.12.2026, тікет #615: справжня точка входу має перевіряти захист до першого вікна. */
    @Test
    public void realEntryPointChecksTheGuard() throws Exception {
        String src = new String(Files.readAllBytes(new File("../launcher-flat/src/main/java/com/gummer/launcher/FancyLauncher.java")
                .toPath()), StandardCharsets.UTF_8);
        int main = src.indexOf("public static void main(");
        int guard = src.indexOf("RedirectGuard.reopenIfNeeded()", main);
        assertTrue(guard > main && guard < src.indexOf("StartSplash.show()", main));
    }

    /** Помічник мовчить про виліт лише, коли він був у попередньому лаунчері і захисту тепер точно немає. */
    @Test
    public void crashUnderTheGuardIsForgottenAfterReopening() {
        assertTrue(RedirectGuard.goneSince(1_000, 2_000, false));
        assertFalse(RedirectGuard.goneSince(3_000, 2_000, false));
        assertFalse(RedirectGuard.goneSince(1_000, 2_000, true));
        assertFalse(RedirectGuard.goneSince(1_000, 2_000, null));
        assertFalse(RedirectGuard.goneSince(0, 2_000, false));
    }

    /** Скачаний файл відкрили двічі за 5 хв: після вдалого перевідкриття відмітки немає, і друге теж спрацює. */
    @Test
    public void secondDownloadedStartReopensToo() throws Exception {
        File mark = new File(tmp.getRoot(), "reopened.txt");
        long now = 1_800_000_000_000L;
        Files.write(mark.toPath(), String.valueOf(now).getBytes(StandardCharsets.UTF_8));
        assertFalse(RedirectGuard.due(mark, now + 1_000));
        RedirectGuard.clear(mark);
        assertTrue(RedirectGuard.due(mark, now + 120_000));
        RedirectGuard.clear(mark);
    }
}
