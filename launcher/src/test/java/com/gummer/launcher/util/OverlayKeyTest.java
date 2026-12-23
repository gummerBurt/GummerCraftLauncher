package com.gummer.launcher.util;

import org.junit.Test;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import static org.junit.Assert.*;

/** 21.12.2026: комбінація клавіш спільноти поверх гри. */
public class OverlayKeyTest {

    @Test
    public void defaultIsShiftTab() {
        for (String s : new String[]{null, "", "  ", "SHIFT", "A", "SHIFT+A", "ALT+TAB", "ALT+F4", "F3", "CTRL+A+B", "дурниця"}) {
            assertEquals(s, OverlayKey.DEFAULT, OverlayKey.parse(s));
        }
        assertEquals("Shift + Tab", OverlayKey.DEFAULT.label());
        assertEquals(OverlayKey.SHIFT, OverlayKey.DEFAULT.mods);
        assertEquals(9, OverlayKey.DEFAULT.vk);
    }

    @Test
    public void savedComesBackTheSame() {
        for (String s : new String[]{"SHIFT+TAB", "CTRL+G", "CTRL+ALT+SHIFT+F12", "INSERT", "HOME", "SHIFT+`", "CTRL+SPACE", "ALT+0", "PGDN"}) {
            assertEquals(s, OverlayKey.parse(s).toString());
            assertEquals(OverlayKey.parse(s), OverlayKey.parse(OverlayKey.parse(s).toString()));
        }
        assertEquals("Ctrl + G", OverlayKey.parse("ctrl + g").label());
        assertEquals("Insert", OverlayKey.parse("INSERT").label());
        assertEquals("Shift + F12", OverlayKey.parse("SHIFT+F12").label());
    }

    @Test
    public void pressedInSettings() {
        assertEquals(OverlayKey.DEFAULT, OverlayKey.of(InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_TAB));
        assertEquals(OverlayKey.parse("CTRL+G"), OverlayKey.of(InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_G));
        // у Java Insert має свій код, у Windows інший
        assertEquals(0x2D, OverlayKey.of(0, KeyEvent.VK_INSERT).vk);
        assertEquals(0x7B, OverlayKey.of(InputEvent.ALT_DOWN_MASK, KeyEvent.VK_F12).vk);
        // ходьба, чат, знімок і налагодження лишаються грі, Alt + Tab і Alt + F4 системі
        assertNull(OverlayKey.of(0, KeyEvent.VK_W));
        assertNull(OverlayKey.of(InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_W));
        assertNull(OverlayKey.of(0, KeyEvent.VK_TAB));
        assertNull(OverlayKey.of(0, KeyEvent.VK_F3));
        assertNull(OverlayKey.of(InputEvent.ALT_DOWN_MASK, KeyEvent.VK_TAB));
        assertNull(OverlayKey.of(InputEvent.ALT_DOWN_MASK, KeyEvent.VK_F4));
        assertNull(OverlayKey.of(InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_ENTER));
    }

    @Test
    public void runningGamesAreCounted() {
        int[] calls = {0};
        RunningGame.addListener(() -> calls[0]++);
        Process a = new Fake(), b = new Fake();
        RunningGame.started(a, 111, "A");
        RunningGame.started(b, 222, null);
        assertTrue(RunningGame.any());
        assertEquals("A", RunningGame.byPid(111).title);
        assertEquals("", RunningGame.byPid(222).title);
        assertNull(RunningGame.byPid(-1));
        assertNull(RunningGame.byPid(333));
        RunningGame.ended(a);
        assertNull(RunningGame.byPid(111));
        assertTrue(RunningGame.any());
        RunningGame.ended(a); // удруге не шкодить
        RunningGame.ended(b);
        assertFalse(RunningGame.any());
        assertEquals(5, calls[0]);
    }

    private static final class Fake extends Process {
        @Override
        public java.io.OutputStream getOutputStream() {
            return null;
        }

        @Override
        public java.io.InputStream getInputStream() {
            return null;
        }

        @Override
        public java.io.InputStream getErrorStream() {
            return null;
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public void destroy() {
        }
    }
}
