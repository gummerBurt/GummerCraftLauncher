/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.gummer.launcher.manage.MemoryAdvice;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.util.Locale;
import java.io.File;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 13.12.2026 (статистика лаунчера: за тиждень 58 тихих вильотів «Could not reserve enough space», «insufficient memory
 * for the Java Runtime Environment» і 19 «memoryCommit», помічник перед ними мовчав). Windows дає програмам пам'ять у
 * межах «ліміту виділення» (оперативна плюс файл підкачки). Якщо зараз вільно менше, ніж грі дано, Java не отримує
 * свого і закривається: одразу чи коли гра дійде до цього обсягу. Перед запуском, з потоку запуску: вільного ліміту
 * досить, ОС не сказала чи це не Windows: одразу далі. Інакше питає: зменшити пам'ять лише на цей запуск, грати як є
 * або скасувати. Налаштування гравця не міняється.
 */
public final class MemoryCheck {

    private static final Logger log = Logger.getLogger(MemoryCheck.class.getName());
    /** Скільки понад -Xmx Java бере собі (класи, потоки, кеш коду, нативні бібліотеки модів), МБ. */
    static final int OVERHEAD = 512;
    /** Менше за це не зменшувати: Minecraft з модами на 1 ГБ однаково не дійде до меню. */
    static final int MIN_FIT = 1024;

    private MemoryCheck() {
    }

    /** Вільний ліміт виділення і оперативна, МБ: {доступно, усього оперативної, ліміт усього}, або null (не Windows, помилка). */
    static long[] status() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) return null;
        try {
            com.sun.jna.platform.win32.WinBase.MEMORYSTATUSEX st = new com.sun.jna.platform.win32.WinBase.MEMORYSTATUSEX();
            if (!com.sun.jna.platform.win32.Kernel32.INSTANCE.GlobalMemoryStatusEx(st)) return null;
            long mb = 1024L * 1024L;
            return new long[]{st.ullAvailPageFile.longValue() / mb, st.ullTotalPhys.longValue() / mb, st.ullTotalPageFile.longValue() / mb};
        } catch (Throwable e) {
            log.log(Level.FINE, "Memory status failed", e);
            return null;
        }
    }

    /** Скільки дати на цей запуск, щоб уміститись (кроком 256 МБ), або 0, якщо зменшувати нікуди. */
    static int fit(long avail, int xmx, int min) {
        long f = (avail - OVERHEAD) / 256 * 256;
        return f >= Math.max(MIN_FIT, min) && f < xmx ? (int) f : 0;
    }

    /**
     * Повертає пам'ять на цей запуск: {@code xmx} як було або менше, якщо гравець вибрав «Зменшити». Кидає
     * {@link LauncherException}, якщо гравець скасував.
     */
    public static int beforeLaunch(final Instance instance, final int xmx) throws LauncherException {
        int mb = check(instance, xmx);
        File f = new File(instance.getContentDir(), LOWERED);
        try {
            if (mb < xmx) {
                f.getParentFile().mkdirs();
                java.nio.file.Files.write(f.toPath(), String.valueOf(mb).getBytes("UTF-8"));
            } else {
                java.nio.file.Files.deleteIfExists(f.toPath());
            }
        } catch (java.io.IOException e) {
            log.info("Memory before launch: not noted: " + e);
        }
        return mb;
    }

    /** 26.12.2026 (тікет #705): до скількох МБ зменшено пам'ять останнього запуску; без файлу не зменшено. */
    private static final String LOWERED = ".gummer/memory-lowered.txt";

    /** Скільки МБ отримала гра, якщо гравець перед останнім запуском погодився зменшити пам'ять, або 0. */
    static int lowered(Instance instance) {
        try {
            File f = new File(instance.getContentDir(), LOWERED);
            return f.isFile() ? Integer.parseInt(new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").trim()) : 0;
        } catch (java.io.IOException | RuntimeException e) {
            return 0;
        }
    }

    private static int check(final Instance instance, final int xmx) throws LauncherException {
        final long[] s = status();
        if (s == null || xmx <= 0 || s[0] <= 0 || s[0] >= xmx + OVERHEAD) return xmx;
        final boolean pageFileOff = s[2] <= s[1] + 256;
        // 26.12.2026 (тікет #705): збірці з модами пропонувало 1 ГБ, і гра вилітала без пам'яті
        final int fit = fit(s[0], xmx, MemoryAdvice.floorForMods(MemoryAdvice.modCount(instance)));
        log.info("Memory before launch: the game gets " + xmx + " MB, Windows can give " + s[0] + " MB now (RAM " + s[1]
                + " MB, commit limit " + s[2] + " MB" + (pageFileOff ? ", no page file" : "") + "), fit " + fit + " MB");
        final int[] answer = {2};
        try {
            SwingUtilities.invokeAndWait(() -> answer[0] = ask(xmx, s[0], fit, pageFileOff));
        } catch (Exception e) {
            return xmx; // вікно не показалось: не заважаємо запуску
        }
        boolean lower = fit > 0 && answer[0] == 0;
        boolean play = fit > 0 ? answer[0] == 1 : answer[0] == 0;
        com.gummer.launcher.stats.HelperStats.memoryWarned(instance, lower ? "fix" : play ? "anyway" : "cancel");
        if (lower) {
            log.info("Memory before launch: lowered to " + fit + " MB for this launch");
            return fit;
        }
        if (play) return xmx;
        throw new LauncherException("Cancelled: not enough memory", tr("memcheck.cancelled"));
    }

    /** З кнопкою «Зменшити»: 0 зменшити, 1 грати як є, інше скасувати. Без неї: 0 грати як є, інше скасувати. */
    private static int ask(int xmx, long avail, int fit, boolean pageFileOff) {
        String text = tr("memcheck.text", MemoryAdvice.gb(xmx), MemoryAdvice.gb(Math.max(0, avail)))
                + (pageFileOff ? " " + tr("memcheck.pageFileOff") : " " + tr(fit > 0 ? "memcheck.closeApps" : "memcheck.closeOnly"));
        String msg = "<html><div style=\"width: 420px\"><b>" + SwingHelper.htmlEscape(tr("memcheck.title")) + "</b><br><br>"
                + SwingHelper.htmlEscape(text) + "</div></html>";
        Object[] options = fit > 0
                ? new Object[]{tr("memcheck.lower", MemoryAdvice.gb(fit)), tr("memcheck.playAnyway"), tr("memcheck.cancel")}
                : new Object[]{tr("memcheck.playAnyway"), tr("memcheck.cancel")};
        return JOptionPane.showOptionDialog(null, msg, tr("memcheck.windowTitle"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[0]);
    }
}
