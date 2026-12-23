package com.gummer.launcher.util;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 15.12.2026 (тікети #420, #422, #431: «untrusted mount point», os error 448). Скачаний {@code GummerCraft.exe} це
 * встановлювач Inno Setup 6.7, який вмикає собі захист RedirectionGuard, а все, що він запускає (лаунчер, а далі гра), цей
 * захист успадковує і не може читати NTFS junction. «Vanilla (Rust)» складає через них вміст модів і закривається.
 *
 * <p>Новий exe цього захисту не вмикає, але він виходить рідко. Тут лаунчер бачить, що його запущено з таким захистом, і ще
 * до першого вікна один раз відкриває себе через Провідник, тобто так само, як ярлик на робочому столі: процес від
 * Провідника захисту встановлювача не має (перевірено пробою з Inno Setup 6.7). Захист самої Windows це не міняє.
 */
public final class RedirectGuard {

    private static final Logger log = Logger.getLogger(RedirectGuard.class.getName());

    /** PROCESS_MITIGATION_POLICY.ProcessRedirectionTrustPolicy, біт 0: EnforceRedirectionTrust. */
    private static final int REDIRECTION_TRUST = 16;
    /** Не частіше разу на стільки: якщо і після Провідника захист є, лаунчер працює як є, а не перезапускається по колу. */
    private static final long AGAIN_MS = 5 * 60_000;

    private interface Kernel extends Library {
        Pointer GetCurrentProcess();

        boolean GetProcessMitigationPolicy(Pointer process, int policy, IntByReference flags, int size);
    }

    private RedirectGuard() {
    }

    /** Чи діє на цей процес заборона читати junction. Не Windows, стара Windows чи збій: false. */
    public static boolean active() {
        return Boolean.TRUE.equals(state());
    }

    /**
     * true: захист діє, false: не діє, null: невідомо (стара Windows без цієї політики, JNA не завантажилась). 17.12.2026
     * (тікет #472): раніше збій ішов у FINE, тож у лозі гравця не було видно, чи лаунчер узагалі перевіряв захист.
     */
    static Boolean state() {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) return false;
        try {
            Kernel k = Native.load("kernel32", Kernel.class);
            IntByReference flags = new IntByReference();
            if (!k.GetProcessMitigationPolicy(k.GetCurrentProcess(), REDIRECTION_TRUST, flags, 4)) {
                log.info("Redirection guard: unknown, GetProcessMitigationPolicy failed, error " + Native.getLastError());
                return null;
            }
            return (flags.getValue() & 1) != 0;
        } catch (Throwable t) {
            log.log(Level.INFO, "Redirection guard: unknown, " + t, t);
            return null;
        }
    }

    /** Відкрити лаунчер заново через Провідник, якщо потрібно. true: новий відкривається, цей має завершитись. */
    public static boolean reopenIfNeeded() {
        File app = LauncherJreUpdate.appDir(true);
        Boolean on = state();
        // 17.12.2026 (тікет #472): стан захисту в лозі на кожному старті, щоб наступний вильот «os error 448» було з чим звірити
        note = "Redirection guard: " + (on == null ? "unknown" : on ? "on" : "off") + ", install " + (app != null ? app : "not found");
        log.info(note);
        if (app == null) return false;
        File mark = new File(app, "reopened.txt");
        if (!Boolean.TRUE.equals(on)) {
            clear(mark);
            return false;
        }
        return reopen(new File(app, "GummerCraft.exe"), mark, System.currentTimeMillis());
    }

    private static volatile String note;

    /**
     * 22.12.2026 (тікет #577): рядок зі станом захисту писався до того, як відкривався logs/launcher.log, і в жодному тікеті
     * його не було. Тепер він повторюється, щойно журнал готовий, і ще раз перед запуском Horizon.
     */
    public static void logState() {
        if (note != null) log.info(note);
    }

    /**
     * 23.12.2026 (тікет #615): гравець натиснув «Відкрити лаунчер ще раз», лаунчер відкрився вже без захисту, а Помічник
     * далі показував той виліт, і гравець замість «Грати» надіслав звіт. true: виліт був до старту цього лаунчера
     * ({@code endedAt}), і тепер захисту точно немає.
     */
    public static boolean goneSince(long endedAt) {
        return goneSince(endedAt, java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime(), state());
    }

    static boolean goneSince(long endedAt, long started, Boolean on) {
        return Boolean.FALSE.equals(on) && endedAt > 0 && endedAt < started;
    }

    /** Чи може лаунчер відкрити себе заново через Провідник (встановлений exe, Windows). */
    public static boolean canReopen() {
        return LauncherJreUpdate.appDir(true) != null;
    }

    /**
     * 17.12.2026 (тікет #472): кнопка у вікні вильоту «os error 448». Лаунчер міг не побачити захисту встановлювача
     * (перевірка не вдалась, стара відмітка), а Horizon уже впав: гравець сам просить відкрити лаунчер як з ярлика.
     * Без перевірки 5 хвилин. true: новий відкривається, цей має завершитись.
     */
    public static boolean reopenNow() {
        File app = LauncherJreUpdate.appDir(true);
        if (app == null) return false;
        File mark = new File(app, "reopened.txt");
        clear(mark);
        return reopen(new File(app, "GummerCraft.exe"), mark, System.currentTimeMillis());
    }

    static boolean reopen(File exe, File mark, long now) {
        try {
            if (!due(mark, now)) {
                note = note + ", already reopened recently, leaving as is";
                log.info("Started under the installer's redirection guard, already reopened recently, leaving as is");
                return false;
            }
            // спершу відмітка: не записалась, то не перезапускаємось (інакше можливе коло)
            Files.write(mark.toPath(), String.valueOf(now).getBytes(StandardCharsets.UTF_8));
            File explorer = new File(System.getenv("SystemRoot"), "explorer.exe");
            new ProcessBuilder(explorer.getAbsolutePath(), exe.getAbsolutePath()).start();
            log.info("Started under the installer's redirection guard, reopening through Explorer");
            return true;
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Could not reopen the launcher through Explorer", e);
            return false;
        }
    }

    /**
     * Лаунчер відкрився без захисту встановлювача: перевідкриття вдалось, відмітка більше не потрібна. Без цього другий запуск
     * скачаного файлу за 5 хв не перевідкривався, і os error 448 повертався.
     */
    static void clear(File mark) {
        try {
            Files.deleteIfExists(mark.toPath());
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Could not clear the reopen mark", e);
        }
    }

    static boolean due(File mark, long now) {
        if (!mark.isFile()) return true;
        try {
            long at = Long.parseLong(new String(Files.readAllBytes(mark.toPath()), StandardCharsets.UTF_8).trim());
            return now - at > AGAIN_MS || now < at;
        } catch (IOException | NumberFormatException e) {
            return false;
        }
    }
}
