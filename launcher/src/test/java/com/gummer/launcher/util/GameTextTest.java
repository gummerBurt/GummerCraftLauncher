package com.gummer.launcher.util;

import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;

/** Вивід гри: UTF-8 і кодування Windows упереміш, розрізані посеред літери шматки (#479, #485). */
public class GameTextTest {

    private static final Charset WIN = Charset.forName("windows-1251");

    private static String feed(byte[] data, int step) {
        GameText t = new GameText(WIN);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < data.length; i += step) {
            int n = Math.min(step, data.length - i);
            byte[] part = new byte[n];
            System.arraycopy(data, i, part, 0, n);
            out.append(t.next(part, n));
        }
        return out.append(t.end()).toString();
    }

    @Test
    public void mixedLines() throws Exception {
        String utf = "Horizon: Неможливо пройти шлях. (os error 448)\n╔══ FunTime ══╗\n";
        String win = "[main/INFO]: Гравець зайшов\n";
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        b.write(utf.getBytes(StandardCharsets.UTF_8));
        b.write(win.getBytes(WIN));
        b.write("без переносу".getBytes(StandardCharsets.UTF_8));
        for (int step : new int[]{1, 3, 7, 1024}) {
            assertEquals("step " + step, utf + win + "без переносу", feed(b.toByteArray(), step));
        }
    }

    @Test
    public void asciiIsShownAtOnce() {
        GameText t = new GameText(WIN);
        byte[] b = "Loading".getBytes(StandardCharsets.US_ASCII);
        assertEquals("Loading", t.next(b, b.length));
    }
}
