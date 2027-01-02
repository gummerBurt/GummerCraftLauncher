/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.stats;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.net.URL;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Анонімна подія «гру запущено» (з 1.33.1), щоб бачити, чим користуються гравці: нашими збірками, Vanilla чи
 * завантажувачами модів. Без неї цього не видно, бо файли Mojang, Fabric, Forge лаунчер качає повз наш CDN.
 *
 * <p>Що надсилається (один запит GET на наш CDN, коли гра стартувала):</p>
 * <ul>
 *   <li>{@code e=launch};</li>
 *   <li>{@code p}: яка збірка. Для наших збірок це назва зі списку на CDN ({@code sdayz-beta}, {@code main-26.2}),
 *       для Vanilla і завантажувачів тип і версія Minecraft ({@code vanilla-1.21.4}, {@code fabric-1.20.1}).
 *       Усе інше (імпортовані збірки, локальні теки) іде як {@code mrpack} чи {@code other}: назви, які гравець
 *       дав сам, не надсилаються ніколи;</li>
 *   <li>{@code i}: анонімний ID установки ({@link InstallId}), якщо він є;</li>
 *   <li>з 1.36.6 {@code j}: Java самого лаунчера (виробник, версія, вбудована чи системна, {@link #javaTag()}) і
 *       {@code f}: вибраний шрифт інтерфейсу ({@link #fontTag()}).</li>
 * </ul>
 *
 * <p>Чого тут немає: ніка, акаунта, списку модів, шляхів, інших даних про комп'ютер (версію лаунчера, ОС і Java, як і в
 * кожному запиті лаунчера, видно із заголовка User-Agent). Слово {@code off} у {@code stats-id.txt} вимикає подію
 * повністю. Порожній {@code launchStatsUrl} у {@code launcher.properties} теж. Запит іде у фоні, помилки мовчки
 * ігноруються: на запуск гри він не впливає.</p>
 */
public final class LaunchStats {

    private static final Logger log = Logger.getLogger(LaunchStats.class.getName());
    /** Лише такі назви йдуть у запит: малі латинські літери, цифри, крапка, дефіс, підкреслення, до 40 символів. */
    private static final Pattern SAFE = Pattern.compile("[a-z0-9][a-z0-9._-]{0,39}");
    private static final String OTHER = "other";

    private LaunchStats() {
    }

    /** Гра стартувала: надіслати подію у фоні. Ніколи не кидає винятків. */
    public static void gameStarted(final Launcher launcher, final Instance instance) {
        try {
            // 17.11.2026: адреса будується у фоні: число своїх модів читає теку mods і опис паку
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    URL url = buildUrl(launcher, instance);
                    if (url != null) send(url);
                }
            }, "launch-stats");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            log.log(Level.FINE, "Launch statistics are unavailable", t);
        }
    }

    /** Адреса події або null, якщо надсилати не треба (вимкнено гравцем, не задано адресу, чужий хост). */
    static URL buildUrl(Launcher launcher, Instance instance) {
        if (instance == null) {
            return null;
        }
        return eventUrl(launcher, "e=launch&p=" + packOf(instance) + "&m=" + ownMods(instance) + "&j=" + javaTag() + "&f=" + fontTag());
    }

    /**
     * 1.36.6 (20.11.2026, після 1.36.5: Inter на Oracle Java 8 малювався вдвічі більшим, а з User-Agent старого exe не
     * видно ні Java, ні виробника): Java, на якій працює сам лаунчер: виробник, версія, вбудована чи системна,
     * напр. {@code oracle-8-system}, {@code azul-17-bundled}. Без шляхів і точних номерів збірок.
     */
    static String javaTag() {
        try {
            String v = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT);
            String vendor = v.contains("oracle") || v.contains("sun micro") ? "oracle"
                    : v.contains("azul") ? "azul"
                    : v.contains("temurin") || v.contains("adoptium") || v.contains("eclipse") || v.contains("adoptopenjdk") ? "temurin"
                    : v.contains("microsoft") ? "microsoft"
                    : v.contains("amazon") ? "amazon"
                    : v.contains("bellsoft") ? "bellsoft"
                    : v.contains("jetbrains") ? "jetbrains" : "other";
            // не через launcher-shared: у старого exe там його власна стара копія без потрібних методів
            String spec = System.getProperty("java.specification.version", "");
            String major = spec.startsWith("1.") ? spec.substring(2) : spec;
            String kind = "system";
            for (File jre = new File(System.getProperty("java.home", "")); jre != null && jre.getParentFile() != null; jre = jre.getParentFile()) {
                if (jre.getName().equalsIgnoreCase("jre")) {
                    if (new File(jre.getParentFile(), "GummerCraft.exe").isFile()) kind = "bundled";
                    break;
                }
            }
            String tag = vendor + "-" + major + "-" + kind;
            return SAFE.matcher(tag).matches() ? tag : OTHER;
        } catch (Throwable t) {
            return OTHER;
        }
    }

    /** 1.36.6: шрифт інтерфейсу, який вибрав лаунчер на старті (властивість gummer.font.used, ставить FancyLauncher). */
    static String fontTag() {
        String f = System.getProperty("gummer.font.used", "");
        return SAFE.matcher(f).matches() ? f : OTHER;
    }

    /**
     * 1.36.6: анонімна подія {@code e=font}: перевірка на старті відкинула шрифт Inter (розміри не ті), лаунчер
     * перейшов на Segoe UI. Так проблему видно в статистиці раніше за скарги. Лише слово причини і {@link #javaTag()}.
     */
    public static void fontFallback(final Launcher launcher, final String reason) {
        try {
            if (reason == null || !SAFE.matcher(reason).matches()) return;
            Thread thread = new Thread(() -> {
                URL url = eventUrl(launcher, "e=font&f=" + reason + "&j=" + javaTag());
                if (url != null) send(url);
            }, "launch-stats");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            log.log(Level.FINE, "Font statistics are unavailable", t);
        }
    }

    /**
     * 17.11.2026: скільки увімкнених модів гравець додав сам (не з модпаку), лише число до 99. Назв модів немає. Щоб
     * бачити, чи користуються керуванням модами і пошуком Modrinth.
     */
    static int ownMods(Instance instance) {
        try {
            int n = 0;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (m.enabled && m.source == com.gummer.launcher.manage.InstanceMods.Source.OWN) n++;
            }
            return Math.min(n, 99);
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 17.11.2026: анонімна подія «встановлено з пошуку Modrinth» ({@code e=add}): лише тип ({@code mod},
     * {@code shader}, {@code resourcepack}, {@code modpack}), без назви проєкту, збірки чи файлу. Ніколи не кидає.
     */
    public static void added(final Launcher launcher, final String kind) {
        try {
            if (kind == null || !SAFE.matcher(kind).matches()) return;
            Thread thread = new Thread(() -> {
                URL url = eventUrl(launcher, "e=add&k=" + kind);
                if (url != null) send(url);
            }, "launch-stats");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            log.log(Level.FINE, "Add statistics are unavailable", t);
        }
    }

    /** Лише слова, числа і назви наших класів: так, як їх складає {@code perf.UiStalls}. */
    private static final Pattern UI_STALLS = Pattern.compile("e=ui&v=[0-9A-Za-z.-]{1,20}(?:&[mntx]=[0-9]{1,12}){4}(?:&s=[A-Za-z0-9_.~,]{1,500})?");

    /**
     * 28.12.2026: анонімна подія {@code e=ui}: скільки разів вікна минулого запуску підвисли довше за 100 мс і в яких
     * методах лаунчера. Викликати з фонового потоку. Ніколи не кидає.
     */
    public static void uiStalls(final Launcher launcher, final String query) {
        try {
            if (query == null || !UI_STALLS.matcher(query).matches()) return;
            URL url = eventUrl(launcher, query);
            if (url != null) send(url);
        } catch (Throwable t) {
            log.log(Level.FINE, "Stall statistics are unavailable", t);
        }
    }

    private static final Pattern FIRST_VALUE = Pattern.compile("[a-z0-9-]{1,12}");

    /**
     * 01.01.2027 (гаммер: «Тиждень даних після релізу це покаже. -- згоден»): анонімна подія {@code e=fr}, де новий гравець
     * зупиняється. {@code p=start}: перше вікно і майстер ({@code c} що обрано в першому вікні, {@code s} до якого кроку
     * майстра дійшли, {@code r} чим закінчилось, {@code d} вибір диска: лише чи змінено, {@code t} секунд);
     * {@code p=ready}: «Готово! Грати» ({@code r} кнопка, {@code k} ярлик); {@code p=game}: «Що далі?» після першої гри. Лише
     * готові слова і числа, ні назв збірок, ні версій, ні букви диска. Раз на установку. Ніколи не кидає.
     */
    public static void firstRun(final Launcher launcher, String page, String... pairs) {
        try {
            final String q = firstQuery(page, pairs);
            if (q == null) return;
            log.info("First run statistics: " + q);
            Thread thread = new Thread(() -> {
                URL url = eventUrl(launcher, q);
                if (url != null) send(url);
            }, "launch-stats");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            log.log(Level.FINE, "First run statistics are unavailable", t);
        }
    }

    /** null, якщо серед значень не лише наше готове слово чи число: тоді не надсилаємо нічого. */
    static String firstQuery(String page, String... pairs) {
        StringBuilder q = new StringBuilder("e=fr&p=").append(page);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] == null || !FIRST_VALUE.matcher(pairs[i + 1]).matches()) return null;
            q.append('&').append(pairs[i]).append('=').append(pairs[i + 1]);
        }
        return q.toString();
    }

    /**
     * 16.11.2026: спільна адреса для анонімних подій ({@code launch}, {@code dl}): база з {@code launchStatsUrl},
     * параметри query і анонімний ID. null, якщо гравець вимкнув статистику, адреси немає або хост не наш.
     */
    static URL eventUrl(Launcher launcher, String query) {
        String base = launcher.getProperties().getProperty("launchStatsUrl");
        if (base == null || base.trim().isEmpty()) {
            return null;
        }
        File baseDir = launcher.getBaseDir();
        if (InstallId.isOff(baseDir)) {
            return null;
        }
        URL url = HttpRequest.url(base.trim());
        if (!isOurHost(url)) {
            return null;
        }
        StringBuilder sb = new StringBuilder(url.toString());
        sb.append(url.getQuery() != null ? '&' : '?').append(query);
        String id = InstallId.get(baseDir);
        if (id != null) {
            sb.append("&i=").append(id);
        }
        return HttpRequest.url(sb.toString());
    }

    /** Що піде в параметр {@code p}: назва нашої збірки, тип і версія для Vanilla та завантажувачів, інакше загальне слово. */
    static String packOf(Instance instance) {
        String name = instance.getKindName(); // копія збірки (17.11.2026): тип і версія оригіналу, не випадкова тека copy-...
        if (name == null) {
            return OTHER;
        }
        name = name.toLowerCase(Locale.ROOT);
        if (instance.isMrpack()) {
            return "mrpack";
        }
        boolean generated = instance.isVanilla() || instance.isLoaderPack();
        boolean ours = !generated && isOurHost(instance.getManifestURL());
        if ((generated || ours) && SAFE.matcher(name).matches()) {
            return name;
        }
        return OTHER;
    }

    static boolean isOurHost(URL url) {
        if (url == null || url.getHost() == null) {
            return false;
        }
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return host.equals("gummercraft.fun") || host.endsWith(".gummercraft.fun");
    }

    static void send(URL url) {
        HttpRequest request = null;
        try {
            request = HttpRequest.get(url);
            request.execute();
            log.fine("Launch statistics sent, response " + request.getResponseCode());
        } catch (Throwable t) {
            log.log(Level.FINE, "Launch statistics were not sent", t);
        } finally {
            if (request != null) {
                try {
                    request.close();
                } catch (Throwable ignored) {
                    // нічого: статистика не має заважати грі
                }
            }
        }
    }
}
