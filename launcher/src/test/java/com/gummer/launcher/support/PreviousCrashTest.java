package com.gummer.launcher.support;

import org.junit.Test;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 22.12.2026 (тікет #591): виліт, після якого гравець запустив гру ще раз, теж потрапляє у звернення. */
public class PreviousCrashTest {

    @Test
    public void crashShortlyBeforeTheLastRun() throws IOException {
        long started = 1_800_000_000_000L;
        assertFalse("останній запуск", SupportService.justBefore(at(started + 20_000), started));
        assertTrue("за 5 хв до запуску", SupportService.justBefore(at(started - 5 * 60_000), started));
        assertFalse("вчорашній", SupportService.justBefore(at(started - 20 * 3_600_000L), started));
        assertFalse("запуск невідомий: докладається як звичайний", SupportService.justBefore(at(started), 0));
        assertTrue(SupportService.previousMark(started - 60_000, started).startsWith("# УВАГА"));
        assertTrue(SupportService.previousMark(started - 60_000, started).endsWith("\n"));
    }

    private static File at(long time) throws IOException {
        File f = File.createTempFile("crash", ".txt");
        f.deleteOnExit();
        assertTrue(f.setLastModified(time));
        return f;
    }
}
