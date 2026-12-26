/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.skcraft.launcher.launch;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 25.12.2026 (тікети #666, #667): скасований запуск не лишає гру у фоні, хоч коли його скасували. */
public class RunnerCancelTest {

    private static final class Game extends Process {
        boolean killed;

        @Override public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() { return 0; }
        @Override public int exitValue() { return 0; }
        @Override public void destroy() { killed = true; }
        @Override public Process destroyForcibly() { killed = true; return this; }
    }

    @Test
    public void notCancelled() throws Exception {
        Runner.Cancel c = new Runner.Cancel();
        Game g = new Game();
        c.check();
        assertSame(g, c.keep(g));
        assertFalse(g.killed);
    }

    /** Крок запуску проковтнув переривання потоку, як «Відеокарта» в #666. */
    @Test
    public void cancelledBeforeStart() throws Exception {
        Runner.Cancel c = new Runner.Cancel();
        c.cancel();
        try {
            c.check();
            fail("гра не має стартувати");
        } catch (InterruptedException expected) {
        }
        Game g = new Game();
        try {
            c.keep(g);
            fail("гра не має залишитись");
        } catch (InterruptedException expected) {
        }
        assertTrue(g.killed);
    }

    @Test
    public void cancelledRightAfterStart() throws Exception {
        Runner.Cancel c = new Runner.Cancel();
        Game g = new Game();
        c.keep(g);
        c.cancel();
        assertTrue(g.killed);
    }
}
