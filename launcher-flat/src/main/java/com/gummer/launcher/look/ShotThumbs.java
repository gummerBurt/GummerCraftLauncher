package com.gummer.launcher.look;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 16.12.2026 (гаммер: «без зайвих прогрузок того самого при кожному відкриванні»): мініатюри скріншотів на диску. Раніше
 * кожне нове вікно керування заново декодувало до 45 повних PNG (Full HD чи 4K, десятки мс кожен); тепер готова
 * мініатюра 320 px читається з {@code cache/shot-thumbs} за кілька мс. Ключ: шлях, розмір і час зміни скріншота, тож
 * змінений чи замінений файл отримує нову мініатюру. Тека не росте без меж: понад {@link #KEEP} файлів давні прибираються.
 */
public final class ShotThumbs {
    private static final Logger log = Logger.getLogger(ShotThumbs.class.getName());
    /** Скільки мініатюр тримати (по 10-20 КБ: до 60 МБ). */
    static final int KEEP = 3000;
    private static volatile boolean trimmed;

    private ShotThumbs() {
    }

    public static File dir(File launcherBase) {
        return new File(launcherBase, "cache/shot-thumbs");
    }

    /** Мініатюра шириною {@code w}: з кешу або з самого файла (і тоді в кеш). null: файл не читається. */
    public static BufferedImage get(File cacheDir, File shot, int w) throws IOException {
        File cached = new File(cacheDir, key(shot, w) + ".jpg");
        if (cached.isFile()) {
            try {
                BufferedImage img = ImageIO.read(cached);
                if (img != null) {
                    cached.setLastModified(System.currentTimeMillis()); // давні прибираються першими
                    return img;
                }
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Bad cached thumb " + cached, e);
            }
        }
        BufferedImage img = ImageIO.read(shot);
        if (img == null) return null;
        int h = Math.max(1, img.getHeight() * w / Math.max(1, img.getWidth()));
        BufferedImage thumb = DevicePixels.resize(img, w, h, false);
        if (thumb.getType() != BufferedImage.TYPE_INT_RGB) { // jpg без прозорості
            BufferedImage rgb = new BufferedImage(thumb.getWidth(), thumb.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgb.createGraphics();
            g.drawImage(thumb, 0, 0, null);
            g.dispose();
            thumb = rgb;
        }
        try {
            if (cacheDir.isDirectory() || cacheDir.mkdirs()) {
                File tmp = new File(cacheDir, cached.getName() + ".tmp");
                if (ImageIO.write(thumb, "jpg", tmp) && (tmp.renameTo(cached) || cached.isFile())) trimOnce(cacheDir);
                else tmp.delete();
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Thumb not cached: " + shot, e); // повна тека чи немає прав: мініатюра все одно показується
        }
        return thumb;
    }

    static String key(File shot, int w) {
        String s = shot.getAbsolutePath() + "|" + shot.length() + "|" + shot.lastModified() + "|" + w;
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 12; i++) b.append(String.format("%02x", d[i]));
            return b.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** Раз за запуск: понад KEEP мініатюр, і найдавніше використані прибираються до 2/3 межі. Це лише наш кеш. */
    private static void trimOnce(File cacheDir) {
        if (trimmed) return;
        trimmed = true;
        File[] all = cacheDir.listFiles((d, n) -> n.endsWith(".jpg"));
        if (all == null || all.length <= KEEP) return;
        Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        int drop = all.length - KEEP * 2 / 3;
        for (int i = 0; i < drop; i++) all[i].delete();
        log.info("Screenshot thumbs: " + drop + " old of " + all.length + " removed");
    }
}
