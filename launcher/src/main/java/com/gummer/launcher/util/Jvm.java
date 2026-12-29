/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import lombok.extern.java.Log;

import java.lang.management.ManagementFactory;

/**
 * 29.12.2026 (тікет #748): пам'ять ПК, номер процесу і час старту без падінь. {@link ManagementFactory} вантажить
 * {@code management.dll}. Коли цього файлу немає (його забрав антивірус чи не дописало оновлення), Java кидає
 * {@link Error}, а не Exception: лаунчер не відкривався взагалі, хоча потрібен цей файл лише для таких дрібниць.
 * Тут кожне значення має запасний шлях, а без нього 0.
 */
@Log
public final class Jvm {

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
    /** Запасний час старту: коли цей клас вперше знадобився. */
    private static final long SEEN = System.currentTimeMillis();
    private static boolean told;

    private Jvm() {
    }

    /** Оперативна пам'ять ПК, байти, або 0, якщо невідомо. */
    public static long totalMemory() {
        try {
            return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getTotalPhysicalMemorySize();
        } catch (Throwable e) {
            tell(e);
            return totalMemoryFallback();
        }
    }

    static long totalMemoryFallback() {
        if (!WINDOWS) return 0;
        try {
            com.sun.jna.platform.win32.WinBase.MEMORYSTATUSEX st = new com.sun.jna.platform.win32.WinBase.MEMORYSTATUSEX();
            return com.sun.jna.platform.win32.Kernel32.INSTANCE.GlobalMemoryStatusEx(st) ? st.ullTotalPhys.longValue() : 0;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** Номер цього процесу (працює і на Java 8), або 0, якщо невідомо. */
    public static long pid() {
        try {
            String n = ManagementFactory.getRuntimeMXBean().getName(); // «1234@host»
            return Long.parseLong(n.substring(0, n.indexOf('@')));
        } catch (Throwable e) {
            tell(e);
            return pidFallback();
        }
    }

    static long pidFallback() {
        try {
            if (WINDOWS) return com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentProcessId();
            Class<?> h = Class.forName("java.lang.ProcessHandle"); // Java 9+
            return (Long) h.getMethod("pid").invoke(h.getMethod("current").invoke(null));
        } catch (Throwable e) {
            return 0;
        }
    }

    /** Коли запустилась ця Java, мс. */
    public static long startedAt() {
        try {
            return ManagementFactory.getRuntimeMXBean().getStartTime();
        } catch (Throwable e) {
            tell(e);
            return SEEN;
        }
    }

    private static synchronized void tell(Throwable e) {
        if (told) return;
        told = true;
        log.warning("The launcher's Java has no working management library (is management.dll missing?), going on without it: " + e);
    }
}
