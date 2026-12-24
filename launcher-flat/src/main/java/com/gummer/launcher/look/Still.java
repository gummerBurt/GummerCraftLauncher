/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.VolatileImage;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 19.12.2026 (гаммер про панель чатів: «це ідеально»): готова картинка компонента на час руху чи переходу. Компонент
 * малюється один раз, а кадр лише копіює пікселі у відеопам'яті, тож кадрів стільки, скільки показує монітор, і
 * в щойно запущеному лаунчері теж (код малювання ще не розігнаний JIT).
 *
 * <p>Пікселі ті самі, що і наживо, лише якщо картинка: {@link VolatileImage} у ЛОГІЧНИХ px (масштаб екрана 125% вона має
 * сама, другий раз множити не можна: літери стають іншої ширини), з тим самим дробовим зсувом, що і компонент у вікні, і
 * НЕПРОЗОРА (на прозорій Java вимикає ClearType). Звірка: {@link #compare}.</p>
 */
public final class Still {
    private static final Logger log = Logger.getLogger(Still.class.getName());

    /** Справжнє малювання компонента (його {@code super.paint}). */
    public interface Real {
        void paint(Graphics g);
    }

    private VolatileImage img;
    private int imgW, imgH;
    /** Частка пікселя, з якою компонент намальовано в картинці. */
    private double offX, offY;
    /**
     * 20.12.2026 (тест гаммера, 175: «в віконному кожен клац по будь-якій збірці спричиняє стрибки сірого тексту під
     * назвами збірок», на весь екран усе добре): частка пікселя з живого малювання компонента ({@link #fraction}).
     * Формула {@link #part} рахує її від кореневої панелі з поправкою, заміряною в розгорнутому вікні; у звичайному
     * вікні рамка Windows зсуває вміст на іншу частку, і картинка переходу лягала на піксель інакше, ніж живий текст.
     */
    private double liveX = Double.NaN, liveY = Double.NaN;
    /** Малюється картинка: живе малювання тут не записувати. */
    static boolean rendering;

    /** Частка пікселя, з якою Swing щойно малював компонент на екрані (NaN: не відомо, тоді за формулою). */
    public void fraction(double x, double y) {
        liveX = x;
        liveY = y;
    }

    /** Частка пікселя з перетворення живого малювання; null, якщо це не екран. */
    public static double[] fractionOf(Graphics g) {
        if (rendering || !(g instanceof Graphics2D)) return null;
        AffineTransform t = ((Graphics2D) g).getTransform();
        return new double[]{t.getTranslateX() - Math.floor(t.getTranslateX() + 1e-6), t.getTranslateY() - Math.floor(t.getTranslateY() + 1e-6)};
    }

    public boolean ready() {
        return img != null;
    }

    /** Помінятись картинками ({@link Ahead}). */
    void swap(Still o) {
        VolatileImage v = img;
        int w = imgW, h = imgH;
        double x = offX, y = offY;
        img = o.img;
        imgW = o.imgW;
        imgH = o.imgH;
        offX = o.offX;
        offY = o.offY;
        o.img = v;
        o.imgW = w;
        o.imgH = h;
        o.offX = x;
        o.offY = y;
        forgetPixels();
        o.forgetPixels();
    }

    private void forgetPixels() {
        give(pixelsImg);
        pixels = null;
        pixelsImg = null;
    }

    /** Картинка того розміру, який зараз у компонента. */
    boolean fits(JComponent c) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        return gc != null && img != null && imgW == whole(c.getWidth() + 2, gc.getDefaultTransform().getScaleX())
                && imgH == whole(c.getHeight() + 2, gc.getDefaultTransform().getScaleY()) && img.validate(gc) == VolatileImage.IMAGE_OK;
    }

    public void drop() {
        give(pixelsImg);
        give(mix);
        pixels = null;
        pixelsImg = null;
        mix = null;
        if (img != null) {
            img.flush();
            img = null;
        }
    }

    /**
     * Зняти компонент; at: де він стоїть (чи стане) у кореневій панелі вікна, логічні px. Не під час малювання.
     *
     * @return false: картинки немає, малювати наживо
     */
    public boolean take(JComponent c, Point at, Real real) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        if (gc == null || c.getWidth() <= 0 || c.getHeight() <= 0) return false;
        double sx = gc.getDefaultTransform().getScaleX(), sy = gc.getDefaultTransform().getScaleY();
        int w = whole(c.getWidth() + 2, sx), h = whole(c.getHeight() + 2, sy);
        try {
            for (int tries = 0; tries < 3; tries++) {
                VolatileImage v = img;
                if (v == null || imgW != w || imgH != h || v.validate(gc) == VolatileImage.IMAGE_INCOMPATIBLE) {
                    drop();
                    v = gc.createCompatibleVolatileImage(w, h, Transparency.OPAQUE);
                    imgW = w;
                    imgH = h;
                    v.validate(gc);
                }
                img = v;
                pixels = null;
                offX = Double.isNaN(liveX) ? part(at.x, sx) : liveX;
                offY = Double.isNaN(liveY) ? part(at.y, sy) : liveY;
                render(c, offX, offY, real, v, w, h, sx, sy, null);
                if (!v.contentsLost()) return true;
            }
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Picture for motion failed", e);
        }
        drop();
        return false;
    }

    /**
     * Перемалювати в готовій картинці лише ділянку (координати компонента): зняти все вікно наново це 8-17 мс, тобто
     * два-три кадри руху, а плашка, що сховалась, займає його частку.
     */
    public boolean patch(JComponent c, Point at, Real real, Rectangle only) {
        VolatileImage v = img;
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        if (v == null || gc == null || v.validate(gc) != VolatileImage.IMAGE_OK) return false;
        pixels = null;
        try {
            render(c, offX, offY, real, v, imgW, imgH, gc.getDefaultTransform().getScaleX(), gc.getDefaultTransform().getScaleY(), only);
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Picture for motion failed", e);
            return false;
        }
        return !v.contentsLost();
    }

    /** Малювання однієї ділянки зі списку. */
    interface Piece {
        void paint(int i, Graphics g);
    }

    /** Картинки тут у відеопам'яті (Direct3D). */
    static boolean fast(JComponent c) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        return gc != null && gc.getImageCapabilities().isAccelerated();
    }

    /**
     * 24.12.2026 ({@link OnePaint}): намалювати ділянки at компонента c у картинку і показати їх на екрані разом. Решта
     * картинки стара, тож на екран ідуть лише ці ділянки, у цілих пікселях екрана.
     *
     * @param f частка пікселя, з якою c малюється наживо
     * @return false: нічого не показано, малювати як завжди
     */
    boolean pieces(JComponent c, double[] f, java.util.List<Rectangle> at, Piece real) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        if (gc == null) return false;
        double sx = gc.getDefaultTransform().getScaleX(), sy = gc.getDefaultTransform().getScaleY();
        int w = whole(c.getWidth() + 2, sx), h = whole(c.getHeight() + 2, sy);
        if (img == null || imgW != w || imgH != h || img.validate(gc) == VolatileImage.IMAGE_INCOMPATIBLE) {
            drop();
            img = gc.createCompatibleVolatileImage(w, h, Transparency.OPAQUE);
            imgW = w;
            imgH = h;
            img.validate(gc);
        }
        offX = f[0];
        offY = f[1];
        Rectangle all = new Rectangle((int) Math.floor(c.getWidth() * sx + offX), (int) Math.floor(c.getHeight() * sy + offY));
        java.awt.geom.Path2D shape = new java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_NON_ZERO);
        RepaintManager rm = RepaintManager.currentManager(c);
        boolean buffered = rm.isDoubleBufferingEnabled();
        Graphics2D b = img.createGraphics();
        try {
            rm.setDoubleBufferingEnabled(false);
            for (int i = 0; i < at.size(); i++) {
                Rectangle r = at.get(i);
                int x = (int) Math.floor(r.x * sx + offX), y = (int) Math.floor(r.y * sy + offY);
                Rectangle d = new Rectangle(x, y, (int) Math.ceil((r.x + r.width) * sx + offX) - x, (int) Math.ceil((r.y + r.height) * sy + offY) - y).intersection(all);
                if (d.isEmpty()) continue;
                shape.append(d, false);
                Graphics2D g = (Graphics2D) b.create();
                try {
                    g.setTransform(new AffineTransform());
                    g.setClip(d);
                    g.setTransform(new AffineTransform(sx, 0, 0, sy, offX, offY));
                    g.setFont(c.getFont());
                    g.setColor(c.getForeground());
                    real.paint(i, g);
                } finally {
                    g.dispose();
                }
            }
        } finally {
            rm.setDoubleBufferingEnabled(buffered);
            b.dispose();
        }
        if (img.contentsLost()) return false;
        Graphics2D g = (Graphics2D) c.getGraphics();
        if (g == null) return false;
        try {
            AffineTransform t = g.getTransform();
            double x = Math.rint(t.getTranslateX() - offX), y = Math.rint(t.getTranslateY() - offY);
            g.setTransform(AffineTransform.getTranslateInstance(x, y));
            g.clip(shape);
            g.setTransform(new AffineTransform(t.getScaleX(), 0, 0, t.getScaleY(), x, y));
            g.drawImage(img, 0, 0, null);
        } finally {
            g.dispose();
        }
        return !img.contentsLost();
    }

    /**
     * Частка пікселя, з якою Swing малює компонент, що стоїть на n логічних px. При дробовому масштабі (125%) буфер Swing
     * додатково зсунуто на -0,25 пікселя (заміряно: -1910,25 для x = 1528). Без цього картинка лягала на піксель
     * лівіше за живе вікно, і фон на час переходу сіпався вліво і назад (гаммер, 19.12.2026).
     */
    private static double part(int n, double scale) {
        double p = n * scale;
        return p - Math.floor(p + 1e-6) - (scale != Math.rint(scale) ? 0.25 : 0);
    }

    private static void render(JComponent c, double fx, double fy, Real real, VolatileImage v, int w, int h, double sx, double sy, Rectangle only) {
        Graphics2D g = v.createGraphics();
        RepaintManager rm = RepaintManager.currentManager(c);
        boolean buffered = rm.isDoubleBufferingEnabled();
        try {
            if (only == null) {
                g.setColor(c.getBackground() != null ? c.getBackground() : Color.BLACK);
                g.fillRect(0, 0, w, h);
            }
            // дробова частина місця: літери лягають на ті самі частки пікселя, що і наживо
            g.translate(fx / sx, fy / sy);
            g.clipRect(0, 0, c.getWidth(), c.getHeight());
            if (only != null) g.clipRect(only.x, only.y, only.width, only.height);
            g.setFont(c.getFont());
            g.setColor(c.getForeground());
            rm.setDoubleBufferingEnabled(false);
            rendering = true;
            real.paint(g);
        } finally {
            rendering = false;
            rm.setDoubleBufferingEnabled(buffered);
            g.dispose();
        }
    }

    /** Найближчий розмір не менший за n, який у пікселях екрана цілий (інакше картинка на екрані розтягувалась би). */
    private static int whole(int n, double scale) {
        for (int k = n; k < n + 100; k++) if (Math.abs(k * scale - Math.rint(k * scale)) < 1e-6) return k;
        return n;
    }

    /** Намалювати картинку замість компонента c; false: картинки немає (відеопам'ять забрали), малювати наживо. */
    public boolean draw(Graphics g0, Component c, float alpha) {
        VolatileImage v = img;
        if (v == null) return false;
        if (v.validate(c.getGraphicsConfiguration()) != VolatileImage.IMAGE_OK) {
            drop();
            return false;
        }
        Graphics2D g = (Graphics2D) g0.create();
        try {
            AffineTransform t = g.getTransform();
            g.clipRect(0, 0, c.getWidth(), c.getHeight());
            g.setTransform(new AffineTransform(t.getScaleX(), 0, 0, t.getScaleY(), Math.rint(t.getTranslateX() - offX), Math.rint(t.getTranslateY() - offY)));
            g.setComposite(alpha >= 1f ? AlphaComposite.SrcOver : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, alpha)));
            g.drawImage(v, 0, 0, null);
        } finally {
            g.dispose();
        }
        return !v.contentsLost();
    }

    /*
     * 19.12.2026 (гаммер: «знов менше фпс»): без Direct3D (NVIDIA, кілька моніторів, слабкі відеокарти) Java змішує дві
     * картинки на весь екран одним потоком, 17-23 мс на кадр: перехід фону 9-14 кадрів замість 41. Тут те саме
     * змішування рахується на всіх ядрах, а на екран лягає вже готова непрозора картинка.
     */
    private int[] pixels;
    private BufferedImage mix, pixelsImg;

    /*
     * 23.12.2026: великі картинки змішування (по 14 МБ на вікно 2560 x 1440) беруться з минулого переходу, а не новими:
     * три нові на кожне перемикання збірки змушували Java збирати сміття посеред руху. М'які посилання: бракує пам'яті,
     * то вони зникають самі.
     */
    private static final java.util.ArrayDeque<java.lang.ref.SoftReference<BufferedImage>> SPARE = new java.util.ArrayDeque<java.lang.ref.SoftReference<BufferedImage>>();

    private static void give(BufferedImage b) {
        if (b == null) return;
        SPARE.addLast(new java.lang.ref.SoftReference<BufferedImage>(b));
        while (SPARE.size() > 3) SPARE.removeFirst();
    }

    /** Картинка w x h; у старій лишається минулий вміст. */
    private static BufferedImage spare(int w, int h) {
        for (java.util.Iterator<java.lang.ref.SoftReference<BufferedImage>> it = SPARE.iterator(); it.hasNext(); ) {
            BufferedImage b = it.next().get();
            if (b != null && (b.getWidth() != w || b.getHeight() != h)) continue;
            it.remove();
            if (b != null) return b;
        }
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }

    static void forget() {
        SPARE.clear();
    }

    /**
     * 24.12.2026: три картинки під розмір компонента наперед, у фоні. Після запуску чи зміни розміру їх виділяло перше
     * перемикання збірки, і перший крок переходу стояв на 25-50 мс довше. З Direct3D вони не потрібні.
     */
    static void prepare(JComponent c) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        if (gc == null || !c.isShowing() || c.getWidth() <= 0 || c.getHeight() <= 0) return;
        VolatileImage probe = gc.createCompatibleVolatileImage(1, 1, Transparency.OPAQUE);
        boolean fast = probe.getCapabilities(gc).isAccelerated();
        probe.flush();
        if (fast) return;
        double sx = gc.getDefaultTransform().getScaleX(), sy = gc.getDefaultTransform().getScaleY();
        final int w = (int) Math.round(whole(c.getWidth() + 2, sx) * sx), h = (int) Math.round(whole(c.getHeight() + 2, sy) * sy);
        int have = 0;
        for (java.lang.ref.SoftReference<BufferedImage> s : SPARE) {
            BufferedImage b = s.get();
            if (b != null && b.getWidth() == w && b.getHeight() == h) have++;
        }
        final int need = 3 - have;
        if (need <= 0) return;
        Thread t = new Thread(() -> {
            for (int i = 0; i < need; i++) {
                final BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                SwingUtilities.invokeLater(() -> give(b));
            }
        }, "GummerCraft stills");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private int[] read(int w, int h) {
        if (pixels == null) {
            give(pixelsImg);
            pixelsImg = spare(w, h);
            Graphics2D g = pixelsImg.createGraphics();
            g.drawImage(img, 0, 0, w, h, null);
            g.dispose();
            pixels = ((java.awt.image.DataBufferInt) pixelsImg.getRaster().getDataBuffer()).getData();
        }
        return pixels;
    }

    /** Ця картинка і поверх неї over з прозорістю alpha (обидві того самого компонента). */
    public boolean drawWith(Still over, Graphics g0, Component c, float alpha) {
        if (alpha <= 0f || !over.ready()) return draw(g0, c, 1f);
        if (alpha >= 1f) return over.draw(g0, c, 1f);
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        VolatileImage v = img, o = over.img;
        if (v == null || gc == null || over.imgW != imgW || over.imgH != imgH || v.getCapabilities(gc).isAccelerated()) {
            return draw(g0, c, 1f) && over.draw(g0, c, alpha);
        }
        if (v.validate(gc) != VolatileImage.IMAGE_OK || o.validate(gc) != VolatileImage.IMAGE_OK) return false;
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.clipRect(0, 0, c.getWidth(), c.getHeight());
            AffineTransform t = g.getTransform();
            int w = (int) Math.round(imgW * t.getScaleX()), h = (int) Math.round(imgH * t.getScaleY());
            read(w, h);
            over.read(w, h);
            if (pixels.length != w * h || over.pixels.length != w * h) return draw(g0, c, 1f) && over.draw(g0, c, alpha);
            if (mix == null || mix.getWidth() != w || mix.getHeight() != h) {
                give(mix);
                mix = spare(w, h);
            }
            g.setTransform(AffineTransform.getTranslateInstance(Math.rint(t.getTranslateX() - offX), Math.rint(t.getTranslateY() - offY)));
            Rectangle r = g.getClipBounds();
            r = r == null ? new Rectangle(w, h) : r.intersection(new Rectangle(w, h));
            if (r.isEmpty()) return true;
            blend(pixels, over.pixels, ((java.awt.image.DataBufferInt) mix.getRaster().getDataBuffer()).getData(), w, r, Math.round(alpha * 256));
            g.setComposite(AlphaComposite.SrcOver);
            g.drawImage(mix, 0, 0, null);
            return true;
        } finally {
            g.dispose();
        }
    }

    /**
     * 23.12.2026: розігнати змішування і розмиття у фоні на старті. Java виконує новий код повільно, доки не скомпілює, і
     * перше перемикання збірки стояло на місці 90 мс (далі 5-6), а перше вікно відкривалось на 8 мс довше.
     */
    public static void warm() {
        int w = 640, h = 360;
        int[] a = new int[w * h], b = new int[w * h], out = new int[w * h];
        for (int i = 0; i < b.length; i += 3) b[i] = 0x808080; // і однакові пікселі, і різні: інакше Java скомпілює лише одну гілку
        for (int i = 0; i < 12; i++) blend(a, b, out, w, new Rectangle(w, h), 100);
        for (int i = 0; i < 1500; i++) blend(a, b, out, w, new Rectangle(0, i % h, w, 1), 1 + i % 255);
        for (int i = 0; i < 12; i++) Backdrop.blur(new BufferedImage(w / 2, h / 2, BufferedImage.TYPE_INT_RGB));
    }

    /** out = a * (256 - k) / 256 + b * k / 256 у прямокутнику r, рядки розкладено по ядрах. */
    static void blend(final int[] a, final int[] b, final int[] out, final int w, final Rectangle r, final int k) {
        final int bands = Math.max(1, Math.min(r.height, (int) ((long) r.width * r.height / 60000) + 1)), n = 256 - k;
        java.util.stream.IntStream.range(0, bands).parallel().forEach(s -> {
            for (int y = r.y + (int) ((long) r.height * s / bands), end = r.y + (int) ((long) r.height * (s + 1) / bands); y < end; y++) {
                for (int i = y * w + r.x, to = i + r.width; i < to; i++) {
                    int p = a[i], q = b[i];
                    out[i] = p == q ? p : ((p & 0xff00ff) * n + (q & 0xff00ff) * k + 0x800080 >>> 8) & 0xff00ff
                            | ((p & 0xff00) * n + (q & 0xff00) * k + 0x8000 >>> 8) & 0xff00;
                }
            }
        });
    }

    /** Проба: наскільки два способи намалювати компонент різняться, у пікселях екрана, крім ділянок skip. */
    public static String compare(JComponent c, Point at, Real one, Real two, java.util.List<Rectangle> skip) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        double sx = gc.getDefaultTransform().getScaleX(), sy = gc.getDefaultTransform().getScaleY();
        int w = whole(c.getWidth() + 2, sx), h = whole(c.getHeight() + 2, sy), pw = (int) Math.round(w * sx), ph = (int) Math.round(h * sy);
        int[][] px = new int[2][];
        for (int k = 0; k < 2; k++) {
            VolatileImage v = gc.createCompatibleVolatileImage(w, h, Transparency.OPAQUE);
            v.validate(gc);
            render(c, part(at.x, sx), part(at.y, sy), k == 0 ? one : two, v, w, h, sx, sy, null);
            BufferedImage out = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.drawImage(v, 0, 0, pw, ph, null);
            g.dispose();
            v.flush();
            px[k] = out.getRGB(0, 0, pw, ph, null, 0, pw);
        }
        int diff = 0, big = 0, max = 0, x0 = pw, y0 = ph, x1 = -1, y1 = -1;
        for (int i = 0; i < px[0].length; i++) {
            int a = px[0][i], b = px[1][i], d = 0;
            for (int q = 0; q < 24; q += 8) d = Math.max(d, Math.abs((a >> q & 255) - (b >> q & 255)));
            if (d > 0 && !skip.isEmpty()) { // що і так малюється наживо, могло зрушити між двома малюваннями
                Point p = new Point((int) (i % pw / sx), (int) (i / pw / sy));
                for (Rectangle r : skip) if (r.x - 1 <= p.x && r.y - 1 <= p.y && p.x <= r.x + r.width && p.y <= r.y + r.height) d = 0;
            }
            if (d > 0) diff++;
            if (d > 3) {
                big++;
                x0 = Math.min(x0, i % pw);
                x1 = Math.max(x1, i % pw);
                y0 = Math.min(y0, i / pw);
                y1 = Math.max(y1, i / pw);
            }
            max = Math.max(max, d);
        }
        return pw + "x" + ph + ", different " + diff + ", by more than 3: " + big + ", max " + max
                + (big > 0 ? ", at " + x0 + "," + y0 + " - " + x1 + "," + y1 : "");
    }
}
