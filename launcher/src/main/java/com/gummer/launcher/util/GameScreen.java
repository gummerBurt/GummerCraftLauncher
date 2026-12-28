/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

import java.awt.Rectangle;

/**
 * 21.12.2026: вікно гри очима Windows для оверлею спільноти: яке вікно на передньому плані, де воно, чи гра забрала собі
 * курсор, гаряча клавіша, повернення в гру. У процес гри лаунчер нічого не вставляє і гри не торкається (на відміну від
 * оверлеїв Steam чи Discord), тож античити і моди його не бачать. Координати всюди у фізичних пікселях.
 */
public final class GameScreen {

    /** Чого немає в jna-platform. */
    private interface Extra extends StdCallLibrary {
        boolean IsIconic(WinDef.HWND hwnd);

        boolean RegisterHotKey(Pointer hwnd, int id, int mods, int vk);

        boolean UnregisterHotKey(Pointer hwnd, int id);

        boolean GetCursorInfo(CursorInfo info);

        boolean IsHungAppWindow(WinDef.HWND w);
    }

    private interface Dwm extends StdCallLibrary {
        int DwmFlush();
    }

    /** CURSORINFO. */
    @Structure.FieldOrder({"cbSize", "flags", "hCursor", "ptScreenPos"})
    public static class CursorInfo extends Structure {
        public int cbSize = size();
        public int flags;
        public Pointer hCursor;
        public WinDef.POINT ptScreenPos;
    }

    private static final int HOTKEY_ID = 0x6743, WM_HOTKEY = 0x0312, MOD_NOREPEAT = 0x4000;
    private static final int GWL_STYLE = -16, WS_CAPTION = 0x00C00000;
    private static volatile Extra extra;
    private static volatile Dwm dwm;
    private static volatile boolean noDwm;

    private GameScreen() {
    }

    public static boolean supported() {
        return Environment.getInstance().getPlatform() == Platform.WINDOWS;
    }

    private static Extra extra() {
        Extra e = extra;
        if (e == null) extra = e = Native.load("user32", Extra.class, W32APIOptions.DEFAULT_OPTIONS);
        return e;
    }

    // ------------------------------------------------------------------ вікна

    public static WinDef.HWND foreground() {
        return User32.INSTANCE.GetForegroundWindow();
    }

    /** Номер процесу вікна або -1. */
    public static long pidOf(WinDef.HWND w) {
        if (w == null) return -1;
        IntByReference pid = new IntByReference();
        User32.INSTANCE.GetWindowThreadProcessId(w, pid);
        return pid.getValue() & 0xffffffffL;
    }

    /** Найбільше видиме вікно процесу (вікно гри, а не дрібні службові) або null. */
    public static WinDef.HWND windowOf(final long pid) {
        if (pid <= 0) return null;
        final WinDef.HWND[] best = {null};
        final long[] area = {-1};
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (pidOf(hwnd) != pid || !User32.INSTANCE.IsWindowVisible(hwnd)) return true;
            WinDef.RECT r = new WinDef.RECT();
            if (!User32.INSTANCE.GetWindowRect(hwnd, r)) return true;
            // згорнуте вікно Windows тримає крихітним за краєм екрана, але це все одно вікно гри
            long a = extra().IsIconic(hwnd) ? Long.MAX_VALUE / 2 : (long) (r.right - r.left) * (r.bottom - r.top);
            if (a > area[0]) {
                area[0] = a;
                best[0] = hwnd;
            }
            return true;
        }, null);
        return best[0];
    }

    /** Межі вмісту вікна (без заголовка і рамки) або null, якщо воно згорнуте чи порожнє. */
    public static Rectangle bounds(WinDef.HWND w) {
        if (w == null || extra().IsIconic(w)) return null;
        WinUser.WINDOWINFO i = new WinUser.WINDOWINFO();
        if (!User32.INSTANCE.GetWindowInfo(w, i)) return null;
        Rectangle r = i.rcClient.toRectangle();
        return r.width < 100 || r.height < 100 ? null : r;
    }

    /** Гра на весь монітор без рамки: справжній повний екран (тоді без фокуса вона згорнеться) або вікно без рамки. */
    public static boolean coversMonitor(WinDef.HWND w) {
        Rectangle r = bounds(w);
        if (r == null || (User32.INSTANCE.GetWindowLong(w, GWL_STYLE) & WS_CAPTION) == WS_CAPTION) return false;
        Rectangle m = monitor(w);
        return m != null && r.contains(m);
    }

    /** Монітор, на якому вікно; null-вікно: основний. */
    public static Rectangle monitor(WinDef.HWND w) {
        WinUser.HMONITOR m = w == null ? User32.INSTANCE.MonitorFromPoint(new WinDef.POINT.ByValue(0, 0), 1) : User32.INSTANCE.MonitorFromWindow(w, 2);
        WinUser.MONITORINFO i = new WinUser.MONITORINFO();
        return User32.INSTANCE.GetMonitorInfo(m, i).booleanValue() ? i.rcMonitor.toRectangle() : null;
    }

    public static boolean iconic(WinDef.HWND w) {
        return w != null && extra().IsIconic(w);
    }

    public static boolean exists(WinDef.HWND w) {
        return w != null && User32.INSTANCE.IsWindow(w);
    }

    /** Поставити вікно лаунчера точно на це місце, без зміни фокуса і порядку вікон. */
    public static void place(WinDef.HWND w, Rectangle r) {
        User32.INSTANCE.SetWindowPos(w, null, r.x, r.y, r.width, r.height, 0x0004 | 0x0010); // NOZORDER | NOACTIVATE
    }

    /** Над усіма іншими вікнами «поверх усіх» (панель задач теж така), без зміни фокуса. */
    public static void top(WinDef.HWND w) {
        if (w == null) return;
        User32.INSTANCE.SetWindowPos(w, new WinDef.HWND(Pointer.createConstant(-1)), 0, 0, 0, 0, 0x0001 | 0x0002 | 0x0010); // NOSIZE | NOMOVE | NOACTIVATE
    }

    /** 28.12.2026: дочекатись, доки Windows справді покаже намальоване на екрані (до одного кадру монітора). */
    public static void shown() {
        if (noDwm) return;
        try {
            if (dwm == null) dwm = Native.load("dwmapi", Dwm.class);
            dwm.DwmFlush();
        } catch (LinkageError | RuntimeException e) {
            noDwm = true;
        }
    }

    /** Вікно наперед, разом з фокусом. Згорнуте спершу розгортається. */
    public static void bring(WinDef.HWND w) {
        if (w == null) return;
        if (extra().IsIconic(w)) User32.INSTANCE.ShowWindow(w, WinUser.SW_RESTORE);
        User32.INSTANCE.SetForegroundWindow(w);
    }

    /**
     * 28.12.2026: наперед без натиснутої комбінації (запитання під час гри). Windows не віддає фокус програмі, у якій гравець
     * нічого не натискав, і лише блимає її кнопкою; потік, приєднаний до вікна на передньому плані, отримує його одразу.
     */
    public static void force(WinDef.HWND w) {
        bring(w);
        WinDef.HWND f = foreground();
        if (w == null || f == null || f.equals(w) || extra().IsHungAppWindow(f)) return;
        WinDef.DWORD mine = new WinDef.DWORD(com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentThreadId());
        WinDef.DWORD theirs = new WinDef.DWORD(User32.INSTANCE.GetWindowThreadProcessId(f, null));
        if (mine.intValue() == theirs.intValue() || !User32.INSTANCE.AttachThreadInput(mine, theirs, true)) return;
        try {
            User32.INSTANCE.SetForegroundWindow(w);
        } finally {
            User32.INSTANCE.AttachThreadInput(mine, theirs, false);
        }
    }

    // ------------------------------------------------------------------ курсор і Esc

    /** Чи видно курсор миші. У світі Minecraft його ховає, у меню, інвентарі та паузі показує. */
    public static boolean cursorShown() {
        CursorInfo i = new CursorInfo();
        if (!extra().GetCursorInfo(i)) return true;
        return i.flags == 1 && i.hCursor != null;
    }

    /**
     * Закрити вікно гри так само, як хрестиком: Minecraft зберігає світ і виходить. 21.12.2026: «Грати разом» в оверлеї
     * перезапускає збірку з модом для гри разом. 23.12.2026: саме команда хрестика, а не WM_CLOSE. Гра до 1.13 (LWJGL 2)
     * WM_CLOSE не ловить: Windows знищує вікно, а гра далі працює невидимою і світ не зберігає. GLFW і SDL з SC_CLOSE
     * отримують свій WM_CLOSE від Windows.
     */
    public static void closeWindow(WinDef.HWND w) {
        if (w != null) User32.INSTANCE.PostMessage(w, WinUser.WM_SYSCOMMAND, new WinDef.WPARAM(0xF060), new WinDef.LPARAM(0)); // SC_CLOSE
    }

    /** Натиснути Esc лише для цього вікна (закрити паузу, яку гра відкрила сама, коли втратила фокус). */
    public static void escape(WinDef.HWND w) {
        if (w == null) return;
        // скан-код 1; у відпускання ще біти «була натиснута» і «відпускається»
        User32.INSTANCE.PostMessage(w, WinUser.WM_KEYDOWN, new WinDef.WPARAM(0x1B), new WinDef.LPARAM(0x00010001L));
        User32.INSTANCE.PostMessage(w, WinUser.WM_KEYUP, new WinDef.WPARAM(0x1B), new WinDef.LPARAM(0xC0010001L));
    }

    // ------------------------------------------------------------------ гаряча клавіша (усе з одного потоку)

    /** false: комбінацію вже зайняла інша програма. */
    public static boolean hold(OverlayKey k) {
        return extra().RegisterHotKey(null, HOTKEY_ID, k.mods | MOD_NOREPEAT, k.vk);
    }

    public static void release() {
        extra().UnregisterHotKey(null, HOTKEY_ID);
    }

    /** Чи натиснули гарячу клавішу від минулої перевірки. */
    public static boolean pressed() {
        boolean hit = false;
        WinUser.MSG m = new WinUser.MSG();
        while (User32.INSTANCE.PeekMessage(m, null, 0, 0, 1)) if (m.message == WM_HOTKEY) hit = true;
        return hit;
    }
}
