/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 23.12.2026 (гаммер: «зроби з лаунчера плавність айфона з коробки»): нерухоме тло вікна (фон збірки, затемнення, скло меню)
 * однією непрозорою картинкою в точках екрана. Раніше кожне перемальовування, навіть кнопки під мишею, заново клало на
 * фон два градієнти і розтягувало скло: половина часу кадру. Картинка складається у фоновому потоці, а поки її немає,
 * компонент малює шари наживо, як раніше, тож на око нічого не міняється.
 *
 * <p>Усе, крім складання, у потоці Swing.</p>
 */
public final class Ground {
    private static final Logger log = Logger.getLogger(Ground.class.getName());
    private static final ExecutorService MAKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft ground");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final List<WeakReference<Ground>> ALL = new ArrayList<WeakReference<Ground>>();

    /** Поточна збірка, попередня (перехід знімає обидві) і ще одна про запас. */
    private static final int KEEP = 3;
    private final LinkedHashMap<List<Object>, BufferedImage> made = new LinkedHashMap<List<Object>, BufferedImage>(4, 0.75F, true);
    private final Set<List<Object>> making = new HashSet<List<Object>>();
    private List<Object> seen;
    private boolean broken;

    public Ground() {
        ALL.add(new WeakReference<Ground>(this));
    }

    /** Старт гри: картинки не тримати. */
    public static void clear() {
        for (Iterator<WeakReference<Ground>> it = ALL.iterator(); it.hasNext(); ) {
            Ground g = it.next().get();
            if (g == null) {
                it.remove();
                continue;
            }
            g.made.clear();
            g.seen = null;
        }
    }

    private static List<Object> key(Rectangle area, double ds, List<Object> what) {
        List<Object> k = new ArrayList<Object>(what);
        k.add(new Rectangle(area));
        k.add(ds);
        return k;
    }

    /**
     * Намалювати тло в area (логічні точки). what: від чого воно залежить, крім місця і масштабу. layers дає малювання шарів
     * у тих самих координатах, що і наживо, з будь-якого потоку (тож лише незмінні значення), або null, якщо якісного
     * фону чи скла ще немає. false: картинки ще немає (або це зменшений знімок під скло вікон), малювати наживо.
     */
    public boolean draw(Graphics2D g, Component c, Rectangle area, List<Object> what, Supplier<Consumer<Graphics2D>> layers) {
        AffineTransform at = g.getTransform();
        if (LookTheme.LITE || broken || area.width <= 0 || area.height <= 0 || !DevicePixels.plain(at) || at.getScaleX() != at.getScaleY()) return false;
        double ds = at.getScaleX();
        List<Object> k = key(area, ds, what);
        BufferedImage img = made.get(k);
        if (img != null) {
            Graphics2D d = (Graphics2D) g.create();
            d.setTransform(AffineTransform.getTranslateInstance(Math.round(at.getTranslateX() + area.x * ds), Math.round(at.getTranslateY() + area.y * ds)));
            d.drawImage(img, 0, 0, null);
            d.dispose();
            return true;
        }
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        if (gc == null || gc.getDefaultTransform().getScaleX() != ds) return false;
        // лише коли вдруге просять те саме чи за мить ніхто не попросив іншого: поки вікно тягнуть за край, кожен кадр інший
        if (k.equals(seen)) make(k, area, ds, layers);
        else {
            final Rectangle still = new Rectangle(area);
            javax.swing.Timer t = new javax.swing.Timer(120, e -> {
                if (k.equals(seen) && made.get(k) == null) make(k, still, ds, layers);
            });
            t.setRepeats(false);
            t.start();
        }
        seen = k;
        return false;
    }

    /** Картинка готова (перехід може починатись); інакше складається у фоні. */
    public boolean ready(double ds, Rectangle area, List<Object> what, Supplier<Consumer<Graphics2D>> layers) {
        if (LookTheme.LITE || broken || area.width <= 0 || area.height <= 0) return true;
        List<Object> k = key(area, ds, what);
        if (made.get(k) != null) return true;
        make(k, area, ds, layers);
        return false;
    }

    private void make(final List<Object> k, Rectangle area, final double ds, Supplier<Consumer<Graphics2D>> layers) {
        if (making.contains(k)) return;
        final Consumer<Graphics2D> paint = layers.get();
        if (paint == null) return;
        making.add(k);
        final int ax = area.x, ay = area.y, pw = (int) Math.ceil(area.width * ds) + 1, ph = (int) Math.ceil(area.height * ds) + 1;
        MAKER.execute(() -> {
            BufferedImage img = null;
            try {
                img = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
                DevicePixels.strips(img, d -> {
                    d.scale(ds, ds);
                    d.translate(-ax, -ay);
                    paint.accept(d);
                });
            } catch (RuntimeException | OutOfMemoryError e) {
                img = null;
                log.log(Level.INFO, "Window background picture failed, painting it live", e);
            }
            final BufferedImage done = img;
            EventQueue.invokeLater(() -> {
                making.remove(k);
                if (done == null) {
                    broken = true;
                    return;
                }
                made.put(k, done);
                Iterator<BufferedImage> it = made.values().iterator();
                while (made.size() > KEEP && it.hasNext()) {
                    it.next();
                    it.remove();
                }
            });
        });
    }
}
