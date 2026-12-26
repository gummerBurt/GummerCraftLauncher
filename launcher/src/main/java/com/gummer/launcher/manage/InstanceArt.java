/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 17.11.2026: своя іконка і свій фон для копії збірки (вирішено: «нехай на свої копії гравці зможуть ставити бекграунд
 * та іконку»). Картинки лежать у теці копії: {@value #ICON} (квадрат 128x128) і {@value #BACKGROUND} (до 2560x1440).
 * Гравець вибирає будь-який PNG, JPG, GIF чи BMP: лаунчер сам обрізає іконку до квадрата і зменшує фон, тож у теці
 * не лежать картинки на десятки мегабайт. З 17.11.2026 і для встановлених версій, завантажувачів і модпаків Modrinth
 * ({@link #supported}); у збірок GummerCraft і StalDayZ оформлення від GummerCraft. Назви файлів лишились «copy-».
 *
 * <p>Прочитане кешується за шляхом, розміром і часом зміни файлу: список збірок питає іконку на кожному малюванні.</p>
 */
public final class InstanceArt {

    public static final String ICON = "copy-icon.png";
    public static final String BACKGROUND = "copy-background.jpg";
    private static final int ICON_SIZE = 128;
    private static final int BG_MAX_W = 2560, BG_MAX_H = 1440;
    private static final long MAX_SOURCE = 40L << 20;

    private static final Map<String, Object[]> CACHE = new java.util.LinkedHashMap<String, Object[]>(64, 0.75f, true);
    /**
     * 23.12.2026: фон 2560 x 1440 це 11 МБ, і фони всіх переглянутих збірок лишались у пам'яті до закриття лаунчера. Понад
     * межу викидаються ті, яких найдовше не показували; дрібні картинки кнопок лишаються.
     */
    private static final long BIG = 1_000_000L, BIG_ALL = Math.min(70_000_000L, Runtime.getRuntime().maxMemory() / 6 / 3);
    /** Файли, які саме читає інший потік. */
    private static final Map<String, java.util.concurrent.FutureTask<BufferedImage>> LOADING = new HashMap<String, java.util.concurrent.FutureTask<BufferedImage>>();

    private InstanceArt() {
    }

    /**
     * Чи можна цій збірці ставити свої картинки і свою назву. 17.11.2026 (власник: «нехай гравець може змінити назву,
     * іконку та бекграунд усіх скачаних збірок, крім збірок гаммеркрафту та сталдейз»): копії і все встановлене, що
     * лаунчер збирає сам (версії Vanilla, завантажувачі, модпаки Modrinth); модпаки з нашого CDN ні.
     */
    public static boolean supported(Instance instance) {
        return instance != null && (instance.isCopy() || instance.isLocal() && instance.isBuiltIn());
    }

    public static File iconFile(Instance instance) {
        return new File(instance.peekDir(), ICON); // 28.11.2026: з малювання рядків, без звертання до диска
    }

    public static File backgroundFile(Instance instance) {
        return new File(instance.peekDir(), BACKGROUND);
    }

    /** Своя іконка копії (128x128) або null. */
    public static BufferedImage icon(Instance instance) {
        return supported(instance) ? load(iconFile(instance)) : null;
    }

    /** Свій фон копії або null. */
    public static BufferedImage background(Instance instance) {
        return supported(instance) ? load(backgroundFile(instance)) : null;
    }

    /** Шлях -> коли востаннє дивились на диск (load кличеться з малювання кожного рядка на кожен кадр). */
    private static final java.util.Map<String, Long> CHECKED = new java.util.concurrent.ConcurrentHashMap<String, Long>();
    /** Як часто перевіряти файл картинки на диску; свою картинку ставлять через setIcon/setBackground, вони скидають. */
    private static final long RECHECK_MS = 2000;

    private static long big(Object[] c) {
        BufferedImage i = (BufferedImage) c[2];
        long n = i == null ? 0 : (long) i.getWidth() * i.getHeight();
        return n >= BIG ? n : 0;
    }

    private static BufferedImage load(final File f) {
        final String key = f.getAbsolutePath();
        long now = System.currentTimeMillis();
        Long seen = CHECKED.get(key);
        if (seen != null && now - seen < RECHECK_MS) {
            java.util.concurrent.FutureTask<BufferedImage> busy;
            synchronized (CACHE) {
                Object[] c = CACHE.get(key);
                if (c != null) return (BufferedImage) c[2];
                busy = LOADING.get(key);
            }
            return busy == null ? null : await(busy); // 23.12.2026: досі це був «файлу немає», і на мить ставав чужий фон
        }
        if (!f.isFile()) {
            synchronized (CACHE) {
                CACHE.remove(key);
            }
            CHECKED.put(key, now);
            return null;
        }
        final long len = f.length(), mod = f.lastModified();
        synchronized (CACHE) {
            Object[] c = CACHE.get(key);
            if (c != null && (Long) c[0] == len && (Long) c[1] == mod) {
                CHECKED.put(key, now);
                return (BufferedImage) c[2];
            }
        }
        java.util.concurrent.FutureTask<BufferedImage> task = new java.util.concurrent.FutureTask<BufferedImage>(() -> readNow(f, key, len, mod)), first;
        synchronized (CACHE) {
            first = LOADING.get(key);
            if (first == null) LOADING.put(key, task);
        }
        CHECKED.put(key, now); // лише коли є кого чекати: інакше інший потік побачив би «файлу немає»
        if (first != null) return await(first);
        try {
            task.run();
        } finally {
            synchronized (CACHE) {
                LOADING.remove(key);
            }
        }
        return await(task);
    }

    private static BufferedImage await(java.util.concurrent.FutureTask<BufferedImage> t) {
        try {
            return t.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException e) {
            return null;
        }
    }

    private static BufferedImage readNow(File f, String key, long len, long mod) {
        BufferedImage img;
        try {
            img = f.getName().endsWith(".gif") ? com.gummer.launcher.swing.MovingImage.open(f) : null; // 22.12.2026: анімація з редактора
            if (img == null) img = ImageIO.read(f);
        } catch (IOException | RuntimeException e) {
            img = null;
        }
        synchronized (CACHE) {
            CACHE.put(key, new Object[]{len, mod, img});
            long all = 0;
            for (Object[] c : CACHE.values()) all += big(c);
            for (java.util.Iterator<Map.Entry<String, Object[]>> it = CACHE.entrySet().iterator(); all > BIG_ALL && it.hasNext(); ) {
                Map.Entry<String, Object[]> e = it.next();
                if (big(e.getValue()) == 0 || e.getKey().equals(key)) continue;
                all -= big(e.getValue());
                it.remove();
                CHECKED.remove(e.getKey());
            }
        }
        return img;
    }

    /** Поставити іконку з будь-якої картинки: середина обрізається до квадрата і зменшується до 128x128. */
    public static void setIcon(Instance instance, File source) throws IOException {
        instance.getDir(); // тека збірки має бути (iconFile її не створює)
        writeIcon(source, iconFile(instance));
    }

    /** Будь-яка картинка в квадратну іконку 128x128 у файл target (16.12.2026: ще й значки папок збірок). */
    public static void writeIcon(File source, File target) throws IOException {
        BufferedImage src = read(source);
        int s = Math.min(src.getWidth(), src.getHeight());
        BufferedImage square = src.getSubimage((src.getWidth() - s) / 2, (src.getHeight() - s) / 2, s, s);
        BufferedImage out = scale(square, Math.min(ICON_SIZE, s), Math.min(ICON_SIZE, s), true);
        File tmp = new File(target.getPath() + ".tmp");
        if (!ImageIO.write(out, "png", tmp)) throw new IOException("PNG");
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        CHECKED.remove(target.getAbsolutePath());
    }

    /** Картинка з файлу з тим самим кешем, що іконки збірок (можна кликати з малювання), або null. */
    public static BufferedImage image(File f) {
        return f == null ? null : load(f);
    }

    /** Будь-яка картинка у фон (до 2560x1440, JPG) у файл target. */
    public static void writeBackground(File source, File target) throws IOException {
        writeBackground(read(source), target);
    }

    /** Поставити фон: більший за 2560x1440 зменшується зі збереженням пропорцій, зберігається як JPG. */
    public static void setBackground(Instance instance, File source) throws IOException {
        instance.getDir();
        writeBackground(read(source), backgroundFile(instance));
    }

    /** Записати фон у файл (зменшення до 2560x1440 зі збереженням пропорцій, JPG). */
    public static void writeBackground(BufferedImage src, File target) throws IOException {
        double k = Math.min(1.0, Math.min(BG_MAX_W / (double) src.getWidth(), BG_MAX_H / (double) src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * k)), h = Math.max(1, (int) Math.round(src.getHeight() * k));
        BufferedImage out = scale(src, w, h, false);
        File tmp = new File(target.getPath() + ".tmp");
        writeJpeg(out, tmp, 0.9f);
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        CHECKED.remove(target.getAbsolutePath());
    }

    /**
     * 16.12.2026 (гаммер: «заміняти картинку "фордж/неофордж/квілт" ітд на свою»): свій логотип над сценою збірки, з
     * редактора інтерфейсу. PNG з прозорістю, не більший за 1024 px по довшому боці.
     */
    public static final String LOGO = "copy-logo.png";
    private static final int LOGO_MAX = 1024;

    public static File logoFile(Instance instance) {
        return new File(instance.peekDir(), LOGO);
    }

    /** Свій логотип збірки або null. */
    public static BufferedImage logo(Instance instance) {
        return supported(instance) ? load(logoFile(instance)) : null;
    }

    public static void setLogo(Instance instance, File source) throws IOException {
        instance.getDir();
        writePicture(source, logoFile(instance), LOGO_MAX);
    }

    /** Будь-яка картинка в PNG з прозорістю, не більший за max px по довшому боці (свої картинки редактора теж). */
    public static void writePicture(File source, File target, int max) throws IOException {
        BufferedImage src = read(source);
        double k = Math.min(1.0, max / (double) Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * k)), h = Math.max(1, (int) Math.round(src.getHeight() * k));
        BufferedImage out = scale(src, w, h, true);
        File dir = target.getParentFile();
        if (dir != null) dir.mkdirs();
        File tmp = new File(target.getPath() + ".tmp");
        if (!ImageIO.write(out, "png", tmp)) throw new IOException("PNG");
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        CHECKED.remove(target.getAbsolutePath());
    }

    /** 22.12.2026: анімований GIF для редактора інтерфейсу як є (кадри зменшує програвач, swing.MovingImage). */
    public static void writeMoving(byte[] gif, File target) throws IOException {
        File dir = target.getParentFile();
        if (dir != null) dir.mkdirs();
        File tmp = new File(target.getPath() + ".tmp");
        Files.write(tmp.toPath(), gif);
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        CHECKED.remove(target.getAbsolutePath());
    }

    /** Файл змінили в обхід setIcon і подібних (редактор повернув копію): перечитати при наступному показі. */
    public static void forget(File f) {
        if (f != null) CHECKED.remove(f.getAbsolutePath());
    }

    /** Прибрати свою іконку чи фон (повернеться оформлення типу збірки). */
    public static void clear(File f) throws IOException {
        Files.deleteIfExists(f.toPath());
        CHECKED.remove(f.getAbsolutePath());
    }

    private static BufferedImage read(File source) throws IOException {
        if (source == null || !source.isFile()) throw new IOException(com.skcraft.launcher.util.SharedLocale.tr("manage.art.noFile"));
        if (source.length() > MAX_SOURCE) throw new IOException(com.skcraft.launcher.util.SharedLocale.tr("manage.art.tooBig"));
        BufferedImage img = ImageIO.read(source);
        if (img == null || img.getWidth() < 1 || img.getHeight() < 1) throw new IOException(com.skcraft.launcher.util.SharedLocale.tr("manage.art.notImage"));
        return img;
    }

    /** Зменшення кроками навпіл (білінійно) і останній крок бікубічно: без «драбинок» і без розмиття. */
    private static BufferedImage scale(BufferedImage src, int dw, int dh, boolean alpha) {
        int type = alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage cur = src;
        while (cur.getWidth() >= dw * 2 && cur.getHeight() >= dh * 2) {
            BufferedImage half = new BufferedImage(Math.max(dw, cur.getWidth() / 2), Math.max(dh, cur.getHeight() / 2), type);
            draw(cur, half, RenderingHints.VALUE_INTERPOLATION_BILINEAR, alpha);
            cur = half;
        }
        BufferedImage out = new BufferedImage(dw, dh, type);
        draw(cur, out, RenderingHints.VALUE_INTERPOLATION_BICUBIC, alpha);
        return out;
    }

    private static void draw(BufferedImage from, BufferedImage to, Object interpolation, boolean alpha) {
        Graphics2D g = to.createGraphics();
        try {
            if (!alpha) { // прозорі місця фону: темні, а не чорні плями після JPG
                g.setColor(new Color(0x0F, 0x10, 0x13));
                g.fillRect(0, 0, to.getWidth(), to.getHeight());
            } else {
                g.setComposite(AlphaComposite.Src);
            }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(from, 0, 0, to.getWidth(), to.getHeight(), null);
        } finally {
            g.dispose();
        }
    }

    private static void writeJpeg(BufferedImage img, File f, float quality) throws IOException {
        Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("jpg");
        if (!it.hasNext()) throw new IOException("JPG");
        ImageWriter w = it.next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(f)) {
            w.setOutput(out);
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(quality);
            w.write(null, new IIOImage(img, null, null), p);
        } finally {
            w.dispose();
        }
    }
}
