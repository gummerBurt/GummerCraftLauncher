/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

/**
 * Готові картинки у фізичних пікселях екрана (16.11.2026, прискорення всіх трьох виглядів). Фони, логотипи і сяйво
 * раніше масштабувались з великої картинки на кожному кадрі анімації (напис біля логотипа 60 разів на секунду,
 * «дихання» кнопки запуску 20 разів); тепер масштабуються один раз під розмір вікна і масштаб Windows, а кадр це
 * просте копіювання пікселів. Малюється з одиничним масштабом по цілому пікселю, тож при 125-150% не розмивається.
 */
public final class DevicePixels {

    private DevicePixels() {
    }

    /** Перетворення без повороту і скосу, з додатним масштабом (звичайне малювання вікна). */
    public static boolean plain(AffineTransform at) {
        return at.getShearX() == 0 && at.getShearY() == 0 && at.getScaleX() > 0 && at.getScaleY() > 0;
    }

    /** Масштаб екрана для цього Graphics (1.0 при 100%, 1.5 при 150%). */
    public static double scale(Graphics2D g) {
        AffineTransform at = g.getTransform();
        return plain(at) ? at.getScaleX() : 1.0;
    }

    /** Розмір у фізичних пікселях для логічного розміру. */
    public static int px(double logical, double scale) {
        return Math.max(1, (int) Math.round(logical * scale));
    }

    /**
     * Якісне зменшення чи збільшення частини картинки (sx, sy, sw, sh) до dw x dh: велике зменшення йде кроками навпіл
     * (білінійно, як усереднення), останній крок бікубічний. Швидше за getScaledInstance і без «драбинок».
     */
    public static BufferedImage resize(Image src, int sx, int sy, int sw, int sh, int dw, int dh, boolean alpha) {
        int type = alpha ? BufferedImage.TYPE_INT_ARGB_PRE : BufferedImage.TYPE_INT_RGB;
        dw = Math.max(1, dw);
        dh = Math.max(1, dh);
        Image cur = src;
        int cx = sx, cy = sy, cw = Math.max(1, sw), ch = Math.max(1, sh);
        while (cw >= dw * 2 || ch >= dh * 2) {
            int nw = Math.max(dw, cw / 2), nh = Math.max(dh, ch / 2);
            BufferedImage half = new BufferedImage(nw, nh, type);
            final Image from = cur;
            final int fx = cx, fy = cy, fw = cw, fh = ch;
            strips(half, g -> {
                g.setComposite(AlphaComposite.Src);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(from, 0, 0, nw, nh, fx, fy, fx + fw, fy + fh, null);
            });
            cur = half;
            cx = 0;
            cy = 0;
            cw = nw;
            ch = nh;
        }
        if (cur instanceof BufferedImage && cw == dw && ch == dh && cx == 0 && cy == 0
                && ((BufferedImage) cur).getWidth() == dw && ((BufferedImage) cur).getHeight() == dh && ((BufferedImage) cur).getType() == type) {
            return (BufferedImage) cur;
        }
        BufferedImage out = new BufferedImage(dw, dh, type);
        // останній крок менший за 2x: великі фони білінійно (бікубічний програмно втричі довший, різниці на око немає),
        // логотипи та іконки бікубічно
        boolean small = (long) dw * dh <= 600_000L;
        final Image from = cur;
        final int fx = cx, fy = cy, fw = cw, fh = ch, tw = dw, th = dh;
        strips(out, g -> {
            g.setComposite(AlphaComposite.Src);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, small ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(from, 0, 0, tw, th, fx, fy, fx + fw, fy + fh, null);
        });
        return out;
    }

    private static final int CORES = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));

    /**
     * 23.12.2026 (гаммер: «перемикання між збірками з кастомним інтерфейсом довше»): намалювати велику картинку смугами в
     * кілька потоків, кожна смуга свій шматок. Фон 2560 x 1440 масштабується за 12 мс замість 37. Маленькі картинки і
     * слабкі процесори: одним потоком, як було.
     */
    static void strips(final BufferedImage out, final java.util.function.Consumer<Graphics2D> paint) {
        final int h = out.getHeight(), n = (long) out.getWidth() * h < 400_000L ? 1 : CORES;
        java.util.List<java.util.concurrent.ForkJoinTask<?>> rest = new java.util.ArrayList<java.util.concurrent.ForkJoinTask<?>>();
        for (int i = n - 1; i >= 0; i--) {
            final Graphics2D g = out.createGraphics();
            if (n > 1) g.clipRect(0, h * i / n, out.getWidth(), h * (i + 1) / n - h * i / n);
            Runnable one = () -> {
                try {
                    paint.accept(g);
                } finally {
                    g.dispose();
                }
            };
            if (i > 0) rest.add(java.util.concurrent.ForkJoinPool.commonPool().submit(one));
            else one.run();
        }
        for (java.util.concurrent.ForkJoinTask<?> t : rest) t.join();
    }

    /**
     * Спільний кеш готових картинок (найдавніше використані викидаються понад ~160 МБ, але не більше чверті пам'яті
     * лаунчера). 18.11.2026: було 64 МБ, а це лише ~4 фони на розгорнутому вікні 1440p, тож при перемиканні збірок
     * фони викидались і масштабувались заново (сторож EdtWatch: 60-100 мс на кожен клік).
     */
    private static final long CACHE_BYTES = Math.min(160L << 20, Runtime.getRuntime().maxMemory() / 4);
    private static long cacheBytes;
    private static final java.util.LinkedHashMap<java.util.List<Object>, BufferedImage> CACHE =
            new java.util.LinkedHashMap<java.util.List<Object>, BufferedImage>(32, 0.75F, true);

    /**
     * Те саме, що {@link #resize(Image, int, int, int, int, int, int, boolean)}, але з кешем: сцени, плитки і кнопки
     * створюються заново при перемиканні збірки, а картинки ті самі. Ключ це сама картинка (за тотожністю) і розміри,
     * тож різний масштаб екрана (вікно між моніторами) тримає обидві версії, а не перераховує їх по черзі.
     */
    public static BufferedImage cached(final Image src, final int sx, final int sy, final int sw, final int sh, final int dw, final int dh, final boolean alpha) {
        java.util.List<Object> key = java.util.Arrays.<Object>asList(new Identity(src), sx, sy, sw, sh, dw, dh, alpha);
        java.util.concurrent.FutureTask<BufferedImage> task;
        boolean mine = false;
        synchronized (DevicePixels.class) {
            BufferedImage img = CACHE.get(key);
            if (img != null) return img;
            task = INFLIGHT.get(key);
            if (task == null) {
                task = new java.util.concurrent.FutureTask<BufferedImage>(() -> resize(src, sx, sy, sw, sh, dw, dh, alpha));
                INFLIGHT.put(key, task);
                mine = true;
            }
        }
        // 28.11.2026: масштабування поза замком. Раніше весь cached був synchronized, і поки фоновий потік рахував
        // великий фон (prewarm, SCALER), потік інтерфейсу стояв навіть за готовим логотипом чи іконкою (проба старту:
        // 170 мс блокувань у DevicePixels.cachedQuick). Та сама картинка рахується один раз, другий потік чекає її.
        BufferedImage img = null;
        try {
            if (mine) task.run();
            img = task.get();
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof RuntimeException) throw (RuntimeException) c;
            if (c instanceof Error) throw (Error) c;
            throw new IllegalStateException(c);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return resize(src, sx, sy, sw, sh, dw, dh, alpha);
        } finally {
            if (mine) {
                synchronized (DevicePixels.class) {
                    INFLIGHT.remove(key);
                    if (img != null) put(key, img);
                }
            }
        }
        return img;
    }

    /** Картинки, що зараз масштабуються (ключ як у CACHE); лише під замком класу. */
    private static final java.util.Map<java.util.List<Object>, java.util.concurrent.FutureTask<BufferedImage>> INFLIGHT = new java.util.HashMap<>();

    /** Покласти в кеш і викинути найдавніші понад межу; лише під замком класу. */
    private static void put(java.util.List<Object> key, BufferedImage img) {
        if (CACHE.put(key, img) == null) cacheBytes += 4L * img.getWidth() * img.getHeight();
        java.util.Iterator<java.util.Map.Entry<java.util.List<Object>, BufferedImage>> it = CACHE.entrySet().iterator();
        while (cacheBytes > CACHE_BYTES && CACHE.size() > 1 && it.hasNext()) {
            BufferedImage old = it.next().getValue();
            if (old == img) break;
            cacheBytes -= 4L * old.getWidth() * old.getHeight();
            it.remove();
        }
    }

    /**
     * 20.11.2026: викинути всі готові картинки (look.MemoryTrim на старті гри). Вікно лаунчера на час гри сховане, а
     * кеш до 160 МБ тримав би пам'ять, поки граєш; після гри потрібні фони порахуються знову.
     */
    public static synchronized void clear() {
        CACHE.clear();
        cacheBytes = 0;
    }

    private static final java.util.concurrent.ExecutorService SCALER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft background scaler");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final java.util.Set<java.util.List<Object>> PENDING = new java.util.HashSet<>();

    /**
     * Кого перемальовувати, коли картинка для малювання в масштабі scale готова: зменшений знімок під розмиття (скло, look.Backdrop)
     * вікна не стосується. 19.12.2026: через такі картинки перехід фону посеред руху перемальовував усе вікно.
     */
    public static Component target(Component c, double scale) {
        return scale < 1 ? NOBODY : c;
    }

    private static final Component NOBODY = new Component() {
    };

    private static boolean closer(int w, int than, int want) {
        return w >= want ? than < want || w < than : than < want && w > than;
    }

    /** Скільки якісних картинок ще рахується для компонента (cachedQuick). */
    private static final java.util.Map<Component, Integer> WAITING = new java.util.WeakHashMap<Component, Integer>();

    /**
     * 23.12.2026: дочекатись усіх картинок, які зараз рахуються (не довше {@code ms}). Лише під заставкою: інакше вікно
     * з'являлось з грубим фоном, і за мить він ставав чітким уже на очах.
     */
    public static void finish(long ms) {
        try {
            SCALER.submit(() -> {
            }).get(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            // не встигла: з'явиться сама, як раніше
        }
    }

    /** Якась якісна картинка ще рахується (чия завгодно). */
    static synchronized boolean busy() {
        return !WAITING.isEmpty();
    }

    /** Для c ще рахується якісна картинка: перехід (look.Stills) чекає на неї, щоб не знімати себе двічі. */
    public static synchronized boolean waiting(Component c) {
        return WAITING.containsKey(c);
    }

    /**
     * 17.11.2026 (власник: «коли ти перемикаєш з віконного в повноекранний, воно взагалі скаче»): уся картинка до
     * dw x dh з кешем, але якщо такого розміру ще немає, а іншого є, одразу віддає той інший (малюється розтягнутим
     * найближчим пікселем, ~1 мс замість 35-45 мс бікубічного), а якісну рахує у фоновому потоці і перемальовує
     * {@code repaint}. Без цього перший кадр нового розміру вікна малювався ~0.1 с, і Windows тим часом показувала
     * старий кадр, обрізаний до нового розміру.
     */
    public static BufferedImage cachedQuick(Image src, int dw, int dh, boolean alpha, Component repaint) {
        java.util.List<Object> key;
        BufferedImage standIn = null;
        synchronized (DevicePixels.class) {
            key = java.util.Arrays.<Object>asList(new Identity(src), 0, 0, src.getWidth(null), src.getHeight(null), dw, dh, alpha);
            BufferedImage img = CACHE.get(key);
            if (img != null) return img;
            for (java.util.Map.Entry<java.util.List<Object>, BufferedImage> e : CACHE.entrySet()) {
                java.util.List<Object> k = e.getKey();
                if (k.get(0).equals(key.get(0)) && k.get(1).equals(0) && k.get(2).equals(0) && k.get(3).equals(key.get(3))
                        && k.get(4).equals(key.get(4)) && k.get(7).equals(alpha)
                        // 23.12.2026: найближча більша, інакше найбільша. Бралась перша-ліпша, часто знімок під розмиття
                        // (чверть розміру), і фон після зміни розміру вікна на мить ставав з великих квадратів
                        && (standIn == null || closer(e.getValue().getWidth(), standIn.getWidth(), dw))) {
                    standIn = e.getValue();
                }
            }
            // 28.11.2026: зовсім нова картинка (фон збірки зі скріншота чи панорами: у кожної збірки свій) теж не
            // рахується в потоці інтерфейсу: поки якісна готується (20-40 мс), малюється сама картинка найближчим
            // пікселем. Раніше перший показ кожної такої збірки масштабував фон тут же (проба перемикання: до 100 мс).
            if ((standIn == null || standIn.getWidth() < dw && standIn.getWidth() < src.getWidth(null)) && repaint != null && src instanceof BufferedImage
                    && ((BufferedImage) src).getWidth() > 0 && ((BufferedImage) src).getHeight() > 0) standIn = (BufferedImage) src;
            if (standIn != null && PENDING.add(key)) {
                if (repaint != null) WAITING.merge(repaint, 1, Integer::sum);
                final java.util.List<Object> k = key;
                SCALER.execute(() -> {
                    try {
                        cached(src, dw, dh, alpha);
                    } finally {
                        synchronized (DevicePixels.class) {
                            PENDING.remove(k);
                        }
                        if (repaint != null) javax.swing.SwingUtilities.invokeLater(() -> {
                            synchronized (DevicePixels.class) {
                                WAITING.computeIfPresent(repaint, (c, n) -> n > 1 ? n - 1 : null);
                            }
                            repaint.repaint();
                        });
                    }
                });
            }
        }
        return standIn != null ? standIn : cached(src, dw, dh, alpha);
    }

    /**
     * 18.11.2026: порахувати картинку dw x dh у фоновому потоці наперед (фони збірок під поточний розмір вікна),
     * щоб клік по збірці брав готову з кешу. Нічого не робить, якщо вона вже є чи рахується.
     */
    public static void prewarm(Image src, int dw, int dh, boolean alpha) {
        if (src == null || src.getWidth(null) <= 0 || dw <= 0 || dh <= 0) return;
        final java.util.List<Object> key;
        synchronized (DevicePixels.class) {
            key = java.util.Arrays.<Object>asList(new Identity(src), 0, 0, src.getWidth(null), src.getHeight(null), dw, dh, alpha);
            if (CACHE.containsKey(key) || !PENDING.add(key)) return;
        }
        SCALER.execute(() -> {
            try {
                cached(src, dw, dh, alpha);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // порахується при показі, як раніше
            } finally {
                synchronized (DevicePixels.class) {
                    PENDING.remove(key);
                }
            }
        });
    }

    /** Уся картинка до dw x dh, з кешем. */
    public static BufferedImage cached(Image src, int dw, int dh, boolean alpha) {
        return cached(src, 0, 0, src.getWidth(null), src.getHeight(null), dw, dh, alpha);
    }

    /** Ключ за тотожністю об'єкта (equals картинки і так тотожність, але так явно і без сюрпризів). */
    private static final class Identity {
        final Object o;

        Identity(Object o) {
            this.o = o;
        }

        @Override
        public boolean equals(Object x) {
            return x instanceof Identity && ((Identity) x).o == o;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(o);
        }
    }

    /** Уся картинка до dw x dh. */
    public static BufferedImage resize(Image src, int dw, int dh, boolean alpha) {
        return resize(src, 0, 0, src.getWidth(null), src.getHeight(null), dw, dh, alpha);
    }

    /**
     * Намалювати готову картинку у фізичних пікселях так, щоб її лівий верхній кут був у логічній точці (x, y).
     * Якщо перетворення незвичайне (поворот), картинка просто розтягується в логічний прямокутник lw x lh.
     */
    public static void draw(Graphics2D g, BufferedImage img, double x, double y, int lw, int lh) {
        AffineTransform at = g.getTransform();
        if (!plain(at)) {
            g.drawImage(img, (int) Math.round(x), (int) Math.round(y), lw, lh, null);
            return;
        }
        Graphics2D d = (Graphics2D) g.create();
        try {
            d.setTransform(AffineTransform.getTranslateInstance(
                    Math.round(at.getTranslateX() + x * at.getScaleX()), Math.round(at.getTranslateY() + y * at.getScaleY())));
            int dw = (int) Math.round(lw * at.getScaleX()), dh = (int) Math.round(lh * at.getScaleY());
            if (Math.abs(img.getWidth() - dw) > 2 || Math.abs(img.getHeight() - dh) > 2) {
                // тимчасова картинка іншого розміру (cachedQuick), поки якісна рахується: швидко, найближчим пікселем
                d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                d.drawImage(img, 0, 0, dw, dh, null);
                return;
            }
            d.drawImage(img, 0, 0, null);
        } finally {
            d.dispose();
        }
    }

    /** Вікно згорнуте: анімації не потрібні. */
    public static boolean iconified(Component c) {
        Window w = c == null ? null : javax.swing.SwingUtilities.getWindowAncestor(c);
        return w instanceof Frame && (((Frame) w).getExtendedState() & Frame.ICONIFIED) != 0;
    }
}
