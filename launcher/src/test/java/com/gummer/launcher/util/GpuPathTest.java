package com.gummer.launcher.util;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;

/** 17.12.2026, тест 1.46 (4): у реєстр відеокарти шлях до Java без «.» і «..» (так його бачить Windows). */
public class GpuPathTest {

    @Test
    public void dotsAreRemoved() {
        File base = new File(System.getProperty("java.io.tmpdir"), "Тестовий лаунчер 1.46").getAbsoluteFile();
        File dotted = new File(new File(new File(base, "."), "runtime"), "java.exe");
        File up = new File(new File(new File(new File(base, "runtime"), "x"), ".."), "java.exe");
        File plain = new File(new File(base, "runtime"), "java.exe");
        assertEquals(plain.getPath(), Gpu.normal(dotted).getPath());
        assertEquals(plain.getPath(), Gpu.normal(up).getPath());
        assertEquals(plain.getPath(), Gpu.normal(plain).getPath());
    }
}
