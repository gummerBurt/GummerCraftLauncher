/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.perf;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Сторож затупів: у підсумок ідуть лише назви класів і методів та числа. */
public class UiStallsTest {

    private static StackTraceElement at(String c, String m) {
        return new StackTraceElement(c, m, "X.java", 1);
    }

    @Test
    public void deepestLauncherCode() {
        assertEquals("ModsPane.fill", UiStalls.placeOf(new StackTraceElement[]{at("java.io.FileInputStream", "read"),
                at("com.gummer.launcher.dialog.ModsPane$Row", "fill"), at("com.skcraft.launcher.dialog.LauncherFrame", "open")}));
        assertEquals("LauncherFrame.open", UiStalls.placeOf(new StackTraceElement[]{at("sun.misc.Unsafe", "park"),
                at("com.skcraft.launcher.dialog.LauncherFrame", "lambda$open$3")}));
        assertEquals("Toast.new", UiStalls.placeOf(new StackTraceElement[]{at("com.gummer.launcher.look.Toast", "<init>")}));
    }

    @Test
    public void withoutOwnCode() {
        assertEquals("RepaintManager.paintDirtyRegions", UiStalls.placeOf(new StackTraceElement[]{at("java.util.HashMap", "get"),
                at("javax.swing.RepaintManager", "paintDirtyRegions"), at("com.gummer.launcher.perf.UiStalls", "dispatchEvent")}));
        assertEquals("other", UiStalls.placeOf(new StackTraceElement[]{at("java.util.HashMap", "get")}));
    }

    @Test
    public void playerInModalWindow() {
        StackTraceElement[] modal = {at("java.lang.Object", "wait"), at("java.awt.EventQueue", "getNextEvent"),
                at("java.awt.EventDispatchThread", "pumpOneEventForFilters"), at("com.gummer.launcher.dialog.AskWindow", "open")};
        assertTrue(UiStalls.waiting(modal));
        assertFalse(UiStalls.waiting(new StackTraceElement[]{at("com.gummer.launcher.dialog.AskWindow", "open")}));
        UiStalls.Stall s = new UiStalls.Stall(1);
        s.see(new StackTraceElement[]{at("com.gummer.launcher.dialog.AskWindow", "build")}, 60);
        s.see(modal, 150);
        s.see(modal, 5000);
        assertEquals("AskWindow.build", s.place());
        assertEquals(150, s.waitAfter);
        assertNull(new UiStalls.Stall(2).place());
    }

    @Test
    public void queryIsAcceptedByStats() throws Exception {
        UiStalls.Tally t = new UiStalls.Tally();
        assertEquals("e=ui&v=1.48.6&m=0&n=0&t=0&x=0", t.query("1.48.6", 0));
        t.add("A.b", 120);
        t.add("A.b", 410);
        t.add("C.d", 700);
        for (int i = 0; i < 6; i++) t.add("E" + i + ".f", 100 + i);
        String q = t.query("1.48.6", 35);
        assertEquals("e=ui&v=1.48.6&m=35&n=9&t=1845&x=700&s=C.d~1~700,A.b~2~530,E5.f~1~105,E4.f~1~104,E3.f~1~103", q);
        java.lang.reflect.Field f = com.gummer.launcher.stats.LaunchStats.class.getDeclaredField("UI_STALLS");
        f.setAccessible(true);
        java.util.regex.Pattern p = (java.util.regex.Pattern) f.get(null);
        assertTrue(p.matcher(q).matches());
        assertTrue(p.matcher(new UiStalls.Tally().query("1.48.6", 1)).matches());
        assertFalse(p.matcher(q + "&p=C:/Users/x").matches());
    }

    @Test
    public void summaryIsTakenOnce() throws Exception {
        File dir = Files.createTempDirectory("ui-stalls").toFile();
        assertNull(UiStalls.take(dir));
        Files.write(new File(dir, UiStalls.FILE).toPath(), "e=ui".getBytes("UTF-8"));
        assertEquals("e=ui", UiStalls.take(dir));
        assertNull(UiStalls.take(dir));
    }
}
