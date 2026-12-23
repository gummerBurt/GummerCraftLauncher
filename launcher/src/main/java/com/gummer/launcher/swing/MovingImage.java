/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 22.12.2026 (гаммер: «чи можна дати можливість в редакторі інтерфейсів ставити картинки ... та кнопки анімаціями»):
 * анімований GIF на сцені чи на кнопці. Сама картинка це перший кадр, тож усе, що про анімацію не знає, показує його;
 * хто малює, бере {@link #now}. Решта кадрів розбирається у фоні. Щоб не з'їсти пам'ять і процесор: не більше
 * {@value #FPS} кадрів на секунду, {@value #FRAMES} кадрів і межа пікселів на картинку й на всі разом (що не вмістилось,
 * стоїть першим кадром). На час гри кадри викидаються ({@link #trim}) і читаються знову, коли вікно повернеться.
 * <p>22.12.2026 (інтерфейси, де рухається кожна кнопка): кадри тримались у розмірі файла, і в межу на всі разом вміщались
 * дві-три кнопки, решта стояла. Тепер вони розбираються під той розмір, у якому картинку малюють ({@link #need}), а місце
 * спершу звільняють ті, яких на екрані вже немає.
 */
public final class MovingImage extends BufferedImage {

    /** Найбільший файл GIF. */
    public static final long FILE_MAX = 10L << 20;
    static final int FPS = 15, FRAMES = 120;
    private static final int SIDE = 640, CANVAS_MAX = 4096, RAW_MAX = 1000;
    private static final long PIXELS = 10_000_000L;
    /** На всі картинки разом: 4 байти на піксель, не більше восьмої частини пам'яті лаунчера. */
    private static final long PIXELS_ALL = Math.min(32_000_000L, Runtime.getRuntime().maxMemory() / 8 / 4);

    private static final long START = System.nanoTime();
    private static final List<Reference<MovingImage>> LIVE = new ArrayList<Reference<MovingImage>>();

    private final File file;
    private volatile Reel reel;
    private boolean loading;
    /** Не розібралось чи не вмістилось: лишається перший кадр. */
    private volatile boolean still;
    /** Скільки пікселів не вмістилось (0: файл не розібрався); звільниться місце, спробувати ще раз. */
    private volatile long noRoom;
    /** Довша сторона кадрів: яка потрібна (0: ще не малювали, береться {@value #SIDE}) і яка в {@link #reel}. */
    private volatile int want, side;
    /** Коли кадр брали востаннє, System.nanoTime. */
    private volatile long used = System.nanoTime();
    private static final long UNUSED = 3_000_000_000L, FORGET = 30_000_000_000L;

    /** Мить, у яку всі анімації стоять, поки {@code LookClip} знімає кадр; -1: ідуть як завжди. Лише з потоку вікна. */
    private static volatile long pinned = -1;

    public static void pin(long ms) {
        pinned = ms;
    }

    private static long clock() {
        long p = pinned;
        return p >= 0 ? p : (System.nanoTime() - START) / 1_000_000L;
    }

    /** Найдовше коло анімацій, які щойно малювались, мс; 0: нічого не рухається; -1: кадри ще розбираються. */
    public static int loop() {
        int max = 0;
        long now = System.nanoTime();
        synchronized (LIVE) {
            for (Reference<MovingImage> w : LIVE) {
                MovingImage m = w.get();
                if (m == null || now - m.used > 1_500_000_000L) continue;
                Reel r = m.reel;
                if (r != null) max = Math.max(max, r.ends[r.ends.length - 1]);
                else if (!m.still) return -1;
            }
        }
        return max;
    }

    private MovingImage(BufferedImage first, File file) {
        super(first.getColorModel(), first.getRaster(), first.isAlphaPremultiplied(), null);
        this.file = file;
    }

    /** Готові кадри і коли кожен закінчується, мс від початку. */
    static final class Reel {
        final BufferedImage[] frames;
        final int[] ends;

        Reel(BufferedImage[] frames, int[] ends) {
            this.frames = frames;
            this.ends = ends;
        }

        int at(long ms) {
            int t = (int) (ms % ends[ends.length - 1]);
            int lo = 0, hi = ends.length - 1;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (ends[mid] > t) hi = mid;
                else lo = mid + 1;
            }
            return lo;
        }

        long pixels() {
            return (long) frames.length * frames[0].getWidth() * frames[0].getHeight();
        }
    }

    /** Файл це GIF з кількома кадрами, який можна програвати (розміри читаються з заголовка). */
    public static boolean animated(File f) {
        try (InputStream in = Files.newInputStream(f.toPath())) {
            return gif(in) && check(ImageIO.createImageInputStream(f));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static boolean animated(byte[] data) {
        try {
            return gif(new ByteArrayInputStream(data)) && check(ImageIO.createImageInputStream(new ByteArrayInputStream(data)));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean gif(InputStream in) throws IOException {
        return in.read() == 'G' && in.read() == 'I' && in.read() == 'F' && in.read() == '8';
    }

    private static boolean check(ImageInputStream s) throws IOException {
        if (s == null) return false;
        try (ImageInputStream in = s) {
            ImageReader r = reader();
            try {
                r.setInput(in, false, false);
                int[] c = canvas(r);
                return c != null && r.getNumImages(true) > 1;
            } finally {
                r.dispose();
            }
        }
    }

    private static ImageReader reader() throws IOException {
        Iterator<ImageReader> it = ImageIO.getImageReadersByFormatName("gif");
        if (!it.hasNext()) throw new IOException("GIF");
        return it.next();
    }

    /** Перший кадр анімованого GIF; null: файл звичайна картинка. */
    public static MovingImage open(File f) {
        if (!animated(f)) return null;
        try {
            Reel one = decode(f, 1, SIDE);
            MovingImage m = new MovingImage(one.frames[0], f);
            synchronized (LIVE) {
                LIVE.add(new WeakReference<MovingImage>(m));
            }
            return m;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Що малювати зараз замість {@code img}: у звичайної картинки вона сама. */
    public static BufferedImage now(BufferedImage img) {
        return img instanceof MovingImage ? ((MovingImage) img).current() : img;
    }

    /** Кадр для малювання в {@code w} x {@code h} пікселів екрана: сильно зменшений береться готовим, інакше сам кадр. */
    public static BufferedImage frameFor(BufferedImage img, int w, int h) {
        if (img instanceof MovingImage) ((MovingImage) img).need(w, h);
        BufferedImage f = now(img);
        return w > f.getWidth() * 0.6 ? f : UiFace.Cache.sized(f, Math.max(1, w), Math.max(1, h));
    }

    /** Картинку малюють у {@code w} x {@code h}: кадри потрібні не менші. Лише росте: та сама картинка може бути на двох кнопках. */
    private void need(int w, int h) {
        double k = Math.max(w / (double) getWidth(), h / (double) getHeight());
        double exact = Math.max(getWidth(), getHeight()) * k;
        int s = 48;
        while (s < exact && s < SIDE) s = (int) Math.ceil(s * 1.25); // сходинками, щоб зміна розміру вікна не розбирала файл щокроку
        s = Math.min(s, SIDE);
        if (s <= want) return;
        want = s;
        if (reel != null && side < s) load();
    }

    /** Скільки мс видно цей кадр далі (доки кадрів немає, спитати за мить; одна нерухома картинка більше не питає). */
    public int left() {
        Reel r = reel;
        if (r == null) return still ? 60_000 : 60;
        long ms = clock();
        return r.ends[r.at(ms)] - (int) (ms % r.ends[r.ends.length - 1]);
    }

    /** Номер кадру зараз; -1: кадрів ще немає. Перший виклик починає їх розбирати. */
    public int frame() {
        used = System.nanoTime();
        Reel r = reel;
        if (r == null) {
            load();
            return -1;
        }
        return r.at(clock());
    }

    private BufferedImage current() {
        int i = frame();
        Reel r = reel;
        return i < 0 || r == null || i >= r.frames.length ? this : r.frames[i];
    }

    private void load() {
        if (still) {
            if (noRoom == 0) return;
            synchronized (LIVE) {
                if (!room(noRoom)) return;
            }
            still = false;
        }
        synchronized (this) {
            if (loading) return;
            loading = true;
        }
        DECODER.execute(() -> {
            try {
                int s = want > 0 ? want : SIDE;
                Reel r = decode(file, FRAMES, s);
                synchronized (LIVE) {
                    if (room(r.pixels())) {
                        reel = r;
                        side = s;
                        noRoom = 0;
                    } else if (reel == null) { // більших кадрів немає куди класти, а менші вже є: лишаються менші
                        noRoom = r.pixels();
                        still = true;
                    }
                }
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                still = true;
            } finally {
                synchronized (MovingImage.this) {
                    loading = false;
                }
            }
        });
    }

    /** 23.12.2026: два потоки на всі анімації. Сім кнопок розбирались у сімох одразу і забирали процесор у переходу. */
    private static final java.util.concurrent.ExecutorService DECODER = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "GummerCraft GIF");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    /** Чи є місце ще для {@code more} пікселів, крім своїх кадрів; кадри картинок, яких уже не малюють, викидаються. Під LIVE. */
    private boolean room(long more) {
        long all = more, now = System.nanoTime();
        List<MovingImage> idle = new ArrayList<MovingImage>();
        for (Iterator<Reference<MovingImage>> it = LIVE.iterator(); it.hasNext(); ) {
            MovingImage m = it.next().get();
            if (m == null) {
                it.remove();
                continue;
            }
            Reel r = m == this ? null : m.reel;
            if (r == null) continue;
            all += r.pixels();
            if (now - m.used > UNUSED) idle.add(m);
        }
        for (MovingImage m : idle) {
            if (all <= PIXELS_ALL && now - m.used < FORGET) continue;
            all -= m.reel.pixels();
            m.reel = null;
        }
        return all <= PIXELS_ALL;
    }

    /** Почалась гра: кадри не потрібні. */
    public static void trim() {
        synchronized (LIVE) {
            for (Reference<MovingImage> w : LIVE) {
                MovingImage m = w.get();
                if (m == null) continue;
                m.reel = null;
                m.still = false;
                m.noRoom = 0;
            }
        }
    }

    // ------------------------------------------------------------------ розбір GIF

    private static int[] canvas(ImageReader r) throws IOException {
        int w = 0, h = 0;
        IIOMetadata sm = r.getStreamMetadata();
        Node d = sm == null ? null : child(sm.getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
        if (d != null) {
            w = num(d, "logicalScreenWidth");
            h = num(d, "logicalScreenHeight");
        }
        if (w <= 0 || h <= 0) {
            w = r.getWidth(0);
            h = r.getHeight(0);
        }
        return w < 1 || h < 1 || w > CANVAS_MAX || h > CANVAS_MAX ? null : new int[]{w, h};
    }

    /** Кадри GIF, складені на полотні, не більше {@code max} і не частіше {@value #FPS} на секунду. */
    static Reel decode(File f, int max, int side) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(f)) {
            if (in == null) throw new IOException("GIF");
            ImageReader r = reader();
            try {
                r.setInput(in, false, false);
                int[] c = canvas(r);
                if (c == null) throw new IOException("GIF size");
                int n = max == 1 ? 1 : Math.min(RAW_MAX, r.getNumImages(true));
                int[] end = new int[n], x = new int[n], y = new int[n];
                String[] after = new String[n];
                int sum = 0;
                for (int i = 0; i < n; i++) {
                    Node m = r.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                    Node pos = child(m, "ImageDescriptor"), ctl = child(m, "GraphicControlExtension");
                    x[i] = pos == null ? 0 : num(pos, "imageLeftPosition");
                    y[i] = pos == null ? 0 : num(pos, "imageTopPosition");
                    int ms = ctl == null ? 0 : num(ctl, "delayTime") * 10;
                    sum += ms <= 10 ? 100 : ms; // як у браузерах: 0 і 10 мс це «звичайна швидкість»
                    end[i] = sum;
                    after[i] = ctl == null ? "none" : text(ctl, "disposalMethod");
                }
                // який початковий кадр видно в кожен крок часу
                boolean[] keep = keep(end, max);
                int kept = 0;
                for (boolean k : keep) if (k) kept++;
                double k = Math.min(1, side / (double) Math.max(c[0], c[1]));
                k = Math.min(k, Math.sqrt(PIXELS / ((double) kept * c[0] * c[1])));
                int w = Math.max(1, (int) Math.round(c[0] * k)), h = Math.max(1, (int) Math.round(c[1] * k));
                List<BufferedImage> frames = new ArrayList<BufferedImage>();
                List<Integer> ends = new ArrayList<Integer>();
                BufferedImage page = new BufferedImage(c[0], c[1], BufferedImage.TYPE_INT_ARGB_PRE);
                for (int i = 0; i < n; i++) {
                    BufferedImage raw;
                    try {
                        raw = r.read(i);
                    } catch (IOException | RuntimeException e) {
                        if (frames.isEmpty()) throw e;
                        break; // обірваний файл: програємо те, що є
                    }
                    BufferedImage back = "restoreToPrevious".equals(after[i]) ? copy(page, c[0], c[1]) : null;
                    Graphics2D g = page.createGraphics();
                    g.drawImage(raw, x[i], y[i], null);
                    g.dispose();
                    if (keep[i]) {
                        frames.add(copy(page, w, h));
                        ends.add(end[i]);
                    } else if (!ends.isEmpty()) {
                        ends.set(ends.size() - 1, end[i]);
                    }
                    if (back != null) {
                        page = back;
                    } else if ("restoreToBackgroundColor".equals(after[i])) {
                        g = page.createGraphics();
                        g.setComposite(AlphaComposite.Clear);
                        g.fillRect(x[i], y[i], raw.getWidth(), raw.getHeight());
                        g.dispose();
                    }
                }
                int[] e = new int[ends.size()];
                for (int i = 0; i < e.length; i++) e[i] = ends.get(i);
                return new Reel(frames.toArray(new BufferedImage[0]), e);
            } finally {
                r.dispose();
            }
        }
    }

    /** Кадри, які лишаються: не частіше FPS і не більше max; пропущений додає свій час попередньому. */
    static boolean[] keep(int[] end, int max) {
        int n = end.length;
        boolean[] keep = new boolean[n];
        double step = Math.max(1000.0 / FPS, end[n - 1] / (double) max);
        double next = 0;
        int kept = 0;
        for (int i = 0; i < n && kept < max; i++) {
            int from = i == 0 ? 0 : end[i - 1];
            if (from + 1 < next) continue;
            keep[i] = true;
            kept++;
            next = Math.max(next + step, from + step / 2);
        }
        return keep;
    }

    private static BufferedImage copy(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        int cw = src.getWidth(), ch = src.getHeight();
        while (cw >= w * 2 && ch >= h * 2) { // навпіл, доки не близько: без «драбинок»
            cw /= 2;
            ch /= 2;
            cur = draw(cur, cw, ch);
        }
        return cur == src || cw != w || ch != h ? draw(cur, w, h) : cur;
    }

    private static BufferedImage draw(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = out.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static Node child(Node p, String name) {
        for (Node c = p == null ? null : p.getFirstChild(); c != null; c = c.getNextSibling()) if (name.equals(c.getNodeName())) return c;
        return null;
    }

    private static String text(Node n, String name) {
        NamedNodeMap a = n.getAttributes();
        Node v = a == null ? null : a.getNamedItem(name);
        return v == null ? "" : v.getNodeValue();
    }

    private static int num(Node n, String name) {
        try {
            return Integer.parseInt(text(n, name));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
