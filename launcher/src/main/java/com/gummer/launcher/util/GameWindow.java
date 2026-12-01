/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * 01.12.2026: вікна процесу гри для пробного запуску «Помічника» ({@link com.gummer.launcher.manage.TrialLaunch}):
 * номер процесу і відсунути його вікна за край екрана (Windows), щоб гра вантажилась, не заважаючи гравцю. Згорнути
 * не можна: згорнута гра на частині версій не малює кадрів і не доходить до меню. Повноекранну гру (options.txt
 * {@code fullscreen:true}) так не відсунеш, тоді вона на хвилину видна. Поза Windows нічого не робить.
 */
public final class GameWindow {

    private static final Logger log = Logger.getLogger(GameWindow.class.getName());
    private static final int OFF = -32000;

    private GameWindow() {
    }

    /** Номер процесу (pid) або -1: Java 9+ {@code Process.pid()}, на Java 8 у Windows через handle. */
    public static long pid(Process p) {
        try {
            Method m = Process.class.getMethod("pid");
            return ((Number) m.invoke(p)).longValue();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Java 8
        }
        if (Environment.getInstance().getPlatform() != Platform.WINDOWS) return -1;
        try {
            Field f = p.getClass().getDeclaredField("handle");
            f.setAccessible(true);
            long handle = f.getLong(p);
            com.sun.jna.platform.win32.WinNT.HANDLE h = new com.sun.jna.platform.win32.WinNT.HANDLE(new com.sun.jna.Pointer(handle));
            return com.sun.jna.platform.win32.Kernel32.INSTANCE.GetProcessId(h);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return -1;
        }
    }

    /**
     * Відсунути за край екрана видимі вікна процесу {@code pid}, які ще на екрані. Кликати кілька разів: Forge і NeoForge
     * спершу показують своє вікно завантаження, гра може створити вікно заново. Повертає, скільки вікон відсунуто.
     */
    public static int hide(final long pid) {
        if (pid <= 0 || Environment.getInstance().getPlatform() != Platform.WINDOWS) return 0;
        try {
            final com.sun.jna.platform.win32.User32 u = com.sun.jna.platform.win32.User32.INSTANCE;
            final int[] moved = {0};
            u.EnumWindows((hwnd, data) -> {
                com.sun.jna.ptr.IntByReference owner = new com.sun.jna.ptr.IntByReference();
                u.GetWindowThreadProcessId(hwnd, owner);
                if (owner.getValue() != pid || !u.IsWindowVisible(hwnd)) return true;
                com.sun.jna.platform.win32.WinDef.RECT r = new com.sun.jna.platform.win32.WinDef.RECT();
                if (!u.GetWindowRect(hwnd, r) || r.left <= OFF / 2) return true;
                // SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE
                if (u.SetWindowPos(hwnd, null, OFF, OFF, 0, 0, 0x0001 | 0x0004 | 0x0010)) moved[0]++;
                return true;
            }, null);
            return moved[0];
        } catch (RuntimeException | LinkageError e) {
            log.info("Game window not moved: " + e);
            return 0;
        }
    }
}
