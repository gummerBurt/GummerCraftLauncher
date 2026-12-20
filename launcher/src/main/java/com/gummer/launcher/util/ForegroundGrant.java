/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.sun.jna.Library;
import com.sun.jna.Native;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 16.12.2026 (гаммер: «тека відкривається під лаунчером, а треба шоб тека відкривалась над всім»): Windows дає вийти
 * наперед лише вікну процесу, з яким людина щойно працювала. Теку показує вже запущений Провідник, а не наш процес, тож
 * його вікно лягало під лаунчер. Перед тим як відкрити теку, лаунчер (він зараз на передньому плані) дозволяє будь-якому
 * процесу стати наперед ({@code AllowSetForegroundWindow(ASFW_ANY)}); дозвіл діє до наступного натискання людини.
 */
public final class ForegroundGrant {
    private static final Logger log = Logger.getLogger(ForegroundGrant.class.getName());
    private static final int ASFW_ANY = -1;

    private interface User32 extends Library {
        boolean AllowSetForegroundWindow(int processId);
    }

    private static volatile User32 user32;
    private static volatile boolean failed;

    private ForegroundGrant() {
    }

    /**
     * Показати файл у Провіднику, виділеним, і вивести вікно Провідника над лаунчером. 16.12.2026 (гаммер: «показати
     * в теці ... тека відкривається під лаунчером, але відкрити теку скріншотів ... відкриває теку вірно»): одного
     * {@link #allowAny} для {@code explorer /select} не вистачило, тож лаунчер, поки він ще на передньому плані, сам
     * знаходить нове вікно Провідника (клас CabinetWClass) і виводить його наперед. false: не Windows чи не вдалось.
     */
    public static boolean revealFile(java.io.File file) {
        if (failed || Environment.getInstance().getPlatform() != Platform.WINDOWS) return false;
        try {
            final java.util.Set<Long> before = explorerWindows(null);
            final String title = file.getParentFile() == null ? "" : file.getParentFile().getName();
            allowAny();
            new ProcessBuilder("explorer.exe", "/select,", file.getAbsolutePath()).start();
            Thread t = new Thread(() -> {
                for (int i = 0; i < 40; i++) {
                    try {
                        Thread.sleep(75);
                    } catch (InterruptedException e) {
                        return;
                    }
                    java.util.Set<Long> now = explorerWindows(title);
                    for (Long h : now) {
                        if (before.contains(h) && i < 10) continue; // спершу чекати нове вікно, потім годиться й старе з цією текою
                        bring(new com.sun.jna.platform.win32.WinDef.HWND(new com.sun.jna.Pointer(h)));
                        return;
                    }
                }
            }, "Explorer to front");
            t.setDaemon(true);
            t.start();
            return true;
        } catch (Throwable t) {
            log.log(Level.INFO, "Could not reveal " + file, t);
            return false;
        }
    }

    /** Вікна Провідника; title не null: лише ті, у заголовку яких ця тека. */
    private static java.util.Set<Long> explorerWindows(final String title) {
        final java.util.Set<Long> out = new java.util.LinkedHashSet<Long>();
        final com.sun.jna.platform.win32.User32 u = com.sun.jna.platform.win32.User32.INSTANCE;
        u.EnumWindows((hwnd, data) -> {
            char[] cls = new char[64];
            u.GetClassName(hwnd, cls, cls.length);
            if (!"CabinetWClass".equals(com.sun.jna.Native.toString(cls)) || !u.IsWindowVisible(hwnd)) return true;
            if (title != null) {
                char[] text = new char[512];
                u.GetWindowText(hwnd, text, text.length);
                if (!com.sun.jna.Native.toString(text).contains(title)) return true;
            }
            out.add(com.sun.jna.Pointer.nativeValue(hwnd.getPointer()));
            return true;
        }, null);
        return out;
    }

    private static void bring(com.sun.jna.platform.win32.WinDef.HWND hwnd) {
        com.sun.jna.platform.win32.User32 u = com.sun.jna.platform.win32.User32.INSTANCE;
        if (isIconic(hwnd)) u.ShowWindow(hwnd, com.sun.jna.platform.win32.WinUser.SW_RESTORE);
        u.SetForegroundWindow(hwnd);
    }

    private interface Iconic extends Library {
        boolean IsIconic(com.sun.jna.platform.win32.WinDef.HWND hwnd);
    }

    private static boolean isIconic(com.sun.jna.platform.win32.WinDef.HWND hwnd) {
        try {
            return Native.load("user32", Iconic.class).IsIconic(hwnd);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Наступне вікно, яке відкриє Провідник (чи інша програма), стане над лаунчером. Не на Windows нічого не робить. */
    public static void allowAny() {
        if (failed || Environment.getInstance().getPlatform() != Platform.WINDOWS) return;
        try {
            if (user32 == null) user32 = Native.load("user32", User32.class);
            user32.AllowSetForegroundWindow(ASFW_ANY);
        } catch (Throwable t) {
            failed = true;
            log.log(Level.FINE, "AllowSetForegroundWindow is unavailable", t);
        }
    }
}
