/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.skcraft.launcher.Launcher;

import javax.imageio.ImageIO;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Фони і логотипи збірок ({@code ui/frame/bg_*.jpg}, {@code logo_*.png}), спільні для всіх трьох виглядів (16.11.2026).
 * До цього кожна сцена (FlatBackgroundPanel, 2, 3) розпаковувала картинку при першому показі збірки прямо в потоці
 * інтерфейсу: перший перехід, скажімо, зі StalDayZ на Vanilla стояв на JPEG (~80 мс з ~200-300 мс кроку, власник:
 * «затуп десь на секунду»). Тепер {@link #warmUp()} після старту розпаковує їх у фоні, а {@link #get} бере готові.
 */
public final class FrameImages {

    /** Збірки з власним оформленням (є bg_ і logo_ у ui/frame). */
    private static final String[] KEYS = {"staldayz", "vanilla", "fabric", "quilt", "forge", "neoforge"};

    /** Сторінки з власним фоном без лого (bg_ у ui/frame). */
    private static final String[] PAGE_KEYS = {"desktop", "modrinth", "curseforge"};

    private static final Map<String, Optional<Image>> CACHE = new ConcurrentHashMap<String, Optional<Image>>();
    private static final AtomicBoolean WARMING = new AtomicBoolean();

    private static volatile boolean warmed;

    /** 18.11.2026: true, коли warmUp розпакував усі фони і логотипи (peek далі знає остаточну відповідь). */
    public static boolean warmedUp() {
        return warmed;
    }

    private FrameImages() {
    }

    /**
     * 18.11.2026: картинка, лише якщо вже розпакована (не читає файл, можна в потоці інтерфейсу без затримки);
     * null - ще не готова або її немає. Для підготовки фонів наперед (prewarm у трьох виглядах).
     */
    public static Image peek(String path) {
        Optional<Image> o = CACHE.get(path);
        return o != null ? o.orElse(null) : null;
    }

    /**
     * 22.11.2026 (власник: «перекласти "З України, з любов'ю!" на "From Ukraine with love!"»): стандартне лого за мовою
     * лаунчера. Шлях у файлі мови (ключ {@code frame.logo}, є лише в англійському), без ключа українське {@code logo.png}.
     * Мова міняється перевідкриттям вікна, тож панелі беруть шлях при створенні.
     */
    public static String logoPath() {
        return com.skcraft.launcher.util.SharedLocale.trOr("frame.logo", "ui/frame/logo.png");
    }

    /** Картинка з ресурсів лаунчера (шлях відносно Launcher.class) або null, якщо її немає чи вона бита. */
    public static Image get(String path) {
        return CACHE.computeIfAbsent(path, FrameImages::read).orElse(null);
    }

    private static Optional<Image> read(String path) {
        try (InputStream in = Launcher.class.getResourceAsStream(path)) {
            return Optional.ofNullable(in != null ? (Image) ImageIO.read(in) : null);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Один раз за запуск: розпакувати всі фони і логотипи у фоновому потоці з низьким пріоритетом. */
    public static void warmUp() {
        if (!WARMING.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            // 18.11.2026: і стандартні фон та логотип (GummerCraft, свої збірки): раніше кожен вигляд читав їх сам
            get("ui/frame/bg.jpg");
            get(logoPath());
            for (String key : KEYS) {
                get("ui/frame/bg_" + key + ".jpg");
                get("ui/frame/logo_" + key + ".png");
            }
            // 28.11.2026: і фони сторінок Modrinth, CurseForge та Робочого столу (лише фон, без лого): у класичному
            // вигляді перший клік на Робочий стіл розпаковував bg_desktop.jpg у потоці інтерфейсу (~175 мс)
            for (String key : PAGE_KEYS) get("ui/frame/bg_" + key + ".jpg");
            warmed = true;
        }, "GummerCraft frame images");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /**
     * Вшите налаштування оформлення збірки {@code ui/frame/frame_<key>.properties}; якщо такого файлу немає, спільне
     * {@code frame_default.properties} (20.11.2026: гравці писали, що лого GummerCraft «стрибає» між версіями. Свій
     * файл зі зсувами лого був лише в main-26.2, а Main 1.21, 1.20 тощо брали значення з коду. Тепер усі збірки зі
     * стандартним лого беруть одне оформлення). null, якщо немає жодного.
     */
    public static java.io.InputStream layoutStream(String key) {
        java.io.InputStream in = com.skcraft.launcher.Launcher.class.getResourceAsStream("ui/frame/frame_" + key + ".properties");
        if (in == null) in = com.skcraft.launcher.Launcher.class.getResourceAsStream("ui/frame/frame_default.properties");
        return in;
    }
}
