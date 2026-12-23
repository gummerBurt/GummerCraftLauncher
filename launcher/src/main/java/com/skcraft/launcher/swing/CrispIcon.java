/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.skcraft.launcher.swing;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;

/**
 * Іконка, чітка на будь-якому масштабі екрана (16.11.2026, редизайн 2).
 *
 * <p>Звичайна {@code ImageIcon(image.getScaledInstance(32, 32))} спершу стискає оригінал до 32 логічних пікселів,
 * а на Windows 125-150% Java ще раз розтягує ці 32 px до 40-48 фізичних, звідси розмиття. Ця іконка тримає оригінал
 * і в {@link #paintIcon} готує картинку одразу у фізичному розмірі (усереднення при стисканні, найближчий піксель
 * при збільшенні, щоб піксель-арт лишався різким), а малює її з одиничним масштабом по цілому пікселю.</p>
 */
public class CrispIcon implements SizedIcon {

    /** Іконка потрібного розміру, чітка на будь-якому масштабі екрана; невідома спершу стає картинкою. */
    public static Icon sized(Icon i, int w, int h) {
        if (i instanceof SizedIcon) return ((SizedIcon) i).resized(w, h);
        BufferedImage src = new BufferedImage(Math.max(1, i.getIconWidth()), Math.max(1, i.getIconHeight()), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = src.createGraphics();
        i.paintIcon(null, g, 0, 0);
        g.dispose();
        return new CrispIcon(src, w, h);
    }

    private final BufferedImage source;
    private final int width, height;
    /** 14.12.2026: після сильного стиснення трохи підгострити (малюнок з дрібними деталями: іконки GummerCraft і StalDayZ). */
    private boolean sharpen;
    /**
     * Готові картинки за фізичним розміром. 28.11.2026 (власник: гальмує «швидке перемикання між модпаками»): був один
     * розмір, а та сама іконка малюється в кількох (рядок списку, вибрана картка, панель запуску), і кожен кадр
     * перемикання наново зменшував її SCALE_AREA_AVERAGING. До 4 розмірів, найстаріший витісняється.
     */
    private final java.util.LinkedHashMap<Long, BufferedImage> cached = new java.util.LinkedHashMap<Long, BufferedImage>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<Long, BufferedImage> e) {
            return size() > 4;
        }
    };

    public CrispIcon(Image source, int width, int height) {
        this.source = toBuffered(source);
        this.width = width;
        this.height = height;
    }

    /** Іконка з ресурсу або порожня, якщо файлу немає (як {@link SwingHelper#createIcon(Class, String, int, int)}). */
    public static Icon of(Class<?> clazz, String name, int width, int height) {
        Image image = SwingHelper.createImage(clazz, name);
        return image != null ? new CrispIcon(image, width, height) : SwingHelper.createIcon(clazz, name, width, height);
    }

    /** {@link #of} з великого малюнка: стиснуте трохи підгострюється, щоб очі, вуса та написи не змивало. */
    public static Icon sharp(Class<?> clazz, String name, int width, int height) {
        Icon icon = of(clazz, name, width, height);
        if (icon instanceof CrispIcon) ((CrispIcon) icon).sharpen = true;
        return icon;
    }

    /** Та сама картинка іншого логічного розміру (наприклад, велика іконка в панелі запуску). */
    @Override
    public CrispIcon resized(int w, int h) {
        CrispIcon icon = new CrispIcon(source, w, h);
        icon.sharpen = sharpen;
        return icon;
    }

    public BufferedImage getSource() {
        return source;
    }

    @Override
    public int getIconWidth() {
        return width;
    }

    @Override
    public int getIconHeight() {
        return height;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            AffineTransform at = g2.getTransform();
            if (at.getShearX() != 0 || at.getShearY() != 0 || at.getScaleX() <= 0 || at.getScaleY() <= 0) {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.drawImage(source, x, y, width, height, null);
                return;
            }
            Point2D p = at.transform(new Point2D.Double(x, y), null);
            int pw = (int) Math.round(width * at.getScaleX()), ph = (int) Math.round(height * at.getScaleY());
            BufferedImage img = physical(pw, ph);
            g2.setTransform(new AffineTransform());
            g2.drawImage(img, (int) Math.round(p.getX()), (int) Math.round(p.getY()), null);
        } finally {
            g2.dispose();
        }
    }

    private BufferedImage physical(int pw, int ph) {
        pw = Math.max(1, pw);
        ph = Math.max(1, ph);
        final long key = ((long) pw << 32) | ph;
        synchronized (cached) {
            BufferedImage hit = cached.get(key);
            if (hit != null) return hit;
        }
        BufferedImage out;
        if (pw == source.getWidth() && ph == source.getHeight()) {
            out = source;
        } else if (pw < source.getWidth() || ph < source.getHeight()) {
            out = toBuffered(source.getScaledInstance(pw, ph, Image.SCALE_AREA_AVERAGING));
            if (sharpen && source.getWidth() >= pw * 2) out = sharpened(out);
        } else {
            // 20.11.2026 (власник: «супер шакальна іконка»): піксель-арт на дробовому масштабі (125%) найближчим пікселем
            // виходив з пікселями різної ширини, а плавно розмитим. Тепер «гостро»: спершу найближчим пікселем у ціле
            // число разів (не менше потрібного), потім усередненням до точного розміру: краї чіткі, пікселі рівні
            int n = (int) Math.ceil(Math.max(pw / (double) source.getWidth(), ph / (double) source.getHeight()) - 1e-9);
            BufferedImage big = new BufferedImage(source.getWidth() * n, source.getHeight() * n, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = big.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(source, 0, 0, big.getWidth(), big.getHeight(), null);
            g.dispose();
            out = big.getWidth() == pw && big.getHeight() == ph ? big
                    : toBuffered(big.getScaledInstance(pw, ph, Image.SCALE_AREA_AVERAGING));
        }
        synchronized (cached) {
            cached.put(key, out);
        }
        return out;
    }

    /** Легка нерізка маска (ядро 1-2-1 / 2-8-2 / 1-2-1, сила 0,6) у кольорах, помножених на прозорість; контур не міняється. */
    private static BufferedImage sharpened(BufferedImage in) {
        int w = in.getWidth(), h = in.getHeight();
        int[] px = in.getRGB(0, 0, w, h, null, 0, w), out = new int[px.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = px[y * w + x] >>> 24, argb = a << 24;
                if (a == 0) continue;
                for (int shift = 16; shift >= 0; shift -= 8) {
                    double sum = 0, own = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = Math.min(w - 1, Math.max(0, x + dx)), ny = Math.min(h - 1, Math.max(0, y + dy));
                            int p = px[ny * w + nx];
                            double v = ((p >> shift) & 255) * (p >>> 24) / 255.0;
                            if (dx == 0 && dy == 0) own = v;
                            sum += v * (dx == 0 && dy == 0 ? 8 : dx == 0 || dy == 0 ? 2 : 1);
                        }
                    }
                    double v = Math.max(0, Math.min(a, own + 0.6 * (own - sum / 20)));
                    argb |= (int) Math.round(v * 255 / a) << shift;
                }
                out[y * w + x] = argb;
            }
        }
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, out, 0, w);
        return b;
    }

    private static BufferedImage toBuffered(Image image) {
        if (image instanceof BufferedImage && ((BufferedImage) image).getType() == BufferedImage.TYPE_INT_ARGB) {
            return (BufferedImage) image;
        }
        ImageIcon loaded = new ImageIcon(image); // дочекатись завантаження getScaledInstance
        int w = Math.max(1, loaded.getIconWidth()), h = Math.max(1, loaded.getIconHeight());
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.drawImage(loaded.getImage(), 0, 0, null);
        g.dispose();
        return b;
    }
}
