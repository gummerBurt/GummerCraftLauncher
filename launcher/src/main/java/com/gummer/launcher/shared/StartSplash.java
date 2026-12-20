package com.gummer.launcher.shared;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * 08.12.2026 (гаммер: «ці 2-3 секунди виглядають як глюк. Якийсь статус бар "прогріваю...завантажую...версія така
 * то...". Живість загалом»). Заставка старту з рядком стану, смужкою і версією.
 * <p>
 * На Windows першою стоїть картинка launch4j з exe (`splashscreen.bmp`): її малює сам exe ще до Java, і поверх неї
 * малювати не можна. Launch4j прибирає її, щойно процес показав перше вікно, тож ця заставка (та сама картинка, той самий
 * розмір і центр екрана) просто стає на її місце, і далі вже живе: етап, смужка, крапки, версія.
 * <p>
 * Малює окремий потік прямо у вікно, а не потік інтерфейсу: на старті потік інтерфейсу зайнятий (налаштування, оформлення,
 * побудова вікна), і заставка, яку малював би він, так само застигла б. Закривається сама, щойно відкрилось будь-яке інше
 * вікно (головне, помилка, завантаження нової версії), або через {@link #MAX_MS}.
 * <p>
 * Клас лежить у launcher-shared, тож він є і в завантажувачі (exe), і в jar лаунчера. Завантажувач вантажить jar через
 * дочірній класлоадер, який спершу питає батьківський: з новим exe лаунчер бере цей клас з exe і продовжує ту саму
 * заставку; зі старим exe класу в exe немає, і лаунчер бере його зі свого jar. Тому міняти тут можна лише сумісно: нові
 * методи jar лаунчера кличе лише через try/catch.
 * <p>
 * Вимкнути: {@code -Dgummer.splash=off}.
 * <p>08.12.2026, реліз 1.44.6 (лише jar): клас тимчасово в модулі {@code launcher}, а не {@code launcher-shared}, бо все з
 * {@code launcher-shared} іде і в завантажувач, а хотфікс без нового exe не має його міняти. З новим exe (патч
 * {@code Лаунчер - робоча/Проби/exe-заставка-Bootstrap-08.12.patch}) перенести назад у {@code launcher-shared}, пакет той самий.</p>
 */
public final class StartSplash {

    private static final Logger log = Logger.getLogger(StartSplash.class.getName());
    /** Розмір картинки (логічні пікселі; на 125% Windows вікно 600x338, як і розтягнута Windows картинка launch4j). */
    static final int W = 480, H = 270;
    /** Найдовше, скільки заставка може висіти. */
    static final long MAX_MS = 40000;
    /** Тексти етапів завантажувача мовою лаунчера: лаунчер записує їх, завантажувач (у якого своєї мови немає) читає. */
    private static final String TEXTS_FILE = "launcher/start-splash.properties";

    private static Window win;
    private static Frame owner;
    private static Thread painter;
    private static AWTEventListener closer;
    private static volatile boolean closing;
    private static long shownAt;

    private static volatile String status = "";
    private static volatile String version = "";
    private static volatile double target;
    private static volatile long stageAt;

    private StartSplash() {
    }

    /** Показати (один раз за процес; якщо вже показано, нічого не робить). Будь-яка помилка лише в журнал. */
    public static synchronized void show() {
        if (win != null || closing) return;
        try {
            if ("off".equalsIgnoreCase(System.getProperty("gummer.splash"))) return;
            if (GraphicsEnvironment.isHeadless()) return;
            final BufferedImage art;
            try (InputStream in = StartSplash.class.getResourceAsStream("start-splash.png")) {
                if (in == null) return;
                art = ImageIO.read(in);
            }
            if (art == null) return;
            GraphicsConfiguration gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
            Rectangle b = gc.getBounds();
            owner = new Frame();
            final Window w = new Window(owner);
            w.setIgnoreRepaint(true);
            w.setFocusableWindowState(false);
            // 08.12.2026 (гаммер: «заставку не бачив ... лаунчер запустився за секунд 6 без жодної заставки»): вікно без
            // фокуса Windows ставить позаду активного вікна (провідника, з якого запустили exe, чи будь-якого іншого), а
            // картинка launch4j тим часом зникає. Поверх усіх, як і картинка launch4j; живе лише до першого іншого вікна
            w.setAlwaysOnTop(true);
            w.setBackground(new Color(9, 9, 14));
            // центр усього екрана (не робочої області без панелі завдань), як у launch4j
            w.setBounds(b.x + (b.width - W) / 2, b.y + (b.height - H) / 2, W, H);
            win = w;
            stageAt = System.nanoTime();
            closer = e -> {
                if (e.getID() == WindowEvent.WINDOW_OPENED && e.getSource() != w && e.getSource() != owner) close();
            };
            Toolkit.getDefaultToolkit().addAWTEventListener(closer, AWTEvent.WINDOW_EVENT_MASK);
            painter = new Thread(() -> paintLoop(w, art), "GummerCraft start splash");
            painter.setDaemon(true);
            w.setVisible(true);
            shownAt = System.nanoTime();
            painter.start();
            log.info("Start splash shown" + sinceJvmStart());
        } catch (Throwable t) {
            log.info("Start splash not shown: " + t);
            close();
        }
    }

    private static volatile String loggedKind;

    /** Етап старту: текст (крапки в кінці анімуються) і докуди дійти смужці (0..1). Без показаної заставки лише запам'ятовує. */
    public static void status(String text, double progress) {
        // 19.12.2026 (гравець: «з кожною обновою лаунчер все довше запускається»): журнал без часу, тож кожен етап
        // заставки пишеться з мітками від старту JVM, щоб бачити, де саме йде час
        String kind = text != null ? text.replaceAll("[0-9]", "") : null; // «збірки: 5 з 28» один раз, а не на кожну
        if (kind != null && !kind.equals(loggedKind)) {
            loggedKind = kind;
            try {
                long ms = System.currentTimeMillis() - java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();
                log.info("Splash stage at " + ms + " ms: " + text);
            } catch (Throwable ignored) {
                // лише журнал
            }
        }
        if (text != null) status = text;
        if (progress > target) {
            target = Math.min(1, progress);
            stageAt = System.nanoTime();
        }
    }

    /** Версія лаунчера в куті заставки. */
    public static void version(String v) {
        if (v != null) version = v;
    }

    public static synchronized boolean isShowing() {
        return win != null && !closing;
    }

    /** Закрити (будь-який потік, можна кілька разів). */
    public static void close() {
        final Window w;
        final Frame o;
        synchronized (StartSplash.class) {
            if (closing) return;
            closing = true;
            w = win;
            o = owner;
            if (closer != null) {
                try {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(closer);
                } catch (Throwable ignored) {
                    // нічого
                }
            }
        }
        if (w == null) return;
        Runnable r = () -> {
            w.dispose();
            if (o != null) o.dispose();
        };
        if (EventQueue.isDispatchThread()) r.run();
        else EventQueue.invokeLater(r);
        log.info("Start splash closed after " + (System.nanoTime() - shownAt) / 1000000 + " ms" + sinceJvmStart());
    }

    // ---- тексти етапів завантажувача ----

    /** Текст для етапу завантажувача з файлу, який лишив лаунчер мовою гравця; немає файлу чи рядка: {@code fallback}. */
    public static String bootText(File baseDir, String key, String fallback) {
        try {
            Properties p = new Properties();
            File f = new File(baseDir, TEXTS_FILE);
            if (f.isFile()) {
                try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                    p.load(r);
                }
            }
            String v = p.getProperty(key);
            return v == null || v.trim().isEmpty() ? fallback : v;
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** Лаунчер записує тексти етапів завантажувача мовою гравця (лише якщо змінились). */
    public static void saveBootTexts(File baseDir, Map<String, String> texts) {
        try {
            File f = new File(baseDir, TEXTS_FILE);
            boolean same = true;
            for (Map.Entry<String, String> e : texts.entrySet()) {
                if (!e.getValue().equals(bootText(baseDir, e.getKey(), null))) same = false;
            }
            if (same) return;
            Properties p = new Properties();
            p.putAll(texts);
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                p.store(w, "GummerCraft start splash texts (written by the launcher)");
            }
            if (!tmp.renameTo(f)) {
                f.delete();
                if (!tmp.renameTo(f)) tmp.delete();
            }
        } catch (Throwable t) {
            log.fine("Start splash texts not saved: " + t);
        }
    }

    // ---- масштаб для завантажувача ----

    /**
     * Лише для завантажувача (exe): заставка запускає AWT раніше, ніж лаунчер встигає виставити збережений масштаб
     * ({@code launcher/ui-scale.txt}, UiScaleFit). Тож завантажувач виставляє його сам до заставки і ставить мітку, за якою
     * лаунчер знає, що це збережений масштаб, а не заданий гравцем.
     */
    public static void applySavedScale(File baseDir) {
        try {
            if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) return;
            if (System.getProperty("java.specification.version", "1.8").startsWith("1.")) return;
            if (System.getProperty("sun.java2d.uiScale") != null) return;
            File f = new File(baseDir, "launcher/ui-scale.txt");
            if (!f.isFile()) return;
            byte[] bytes = new byte[(int) Math.min(f.length(), 64)];
            try (InputStream in = new FileInputStream(f)) {
                int n = in.read(bytes);
                if (n <= 0) return;
                double v = Double.parseDouble(new String(bytes, 0, n, StandardCharsets.UTF_8).trim());
                if (v < 1.0 || v > 4.0) return;
                System.setProperty("sun.java2d.uiScale", String.format(Locale.ROOT, "%.2f", v));
                System.setProperty("gummer.uiScale.saved", "1");
            }
        } catch (Throwable t) {
            // без збереженого масштабу: лаунчер виставить його сам при перезапуску, як і до заставки
        }
    }

    // ---- малювання ----

    private static void paintLoop(Window w, BufferedImage art) {
        double shown = 0;
        long t0 = System.nanoTime();
        BufferedImage buf = null;
        double scale = 1;
        Font statusFont = new Font(Font.DIALOG, Font.PLAIN, 13);
        Font versionFont = new Font(Font.DIALOG, Font.PLAIN, 11);
        try {
            while (!closing) {
                if (System.nanoTime() - t0 > MAX_MS * 1000000L) {
                    close();
                    break;
                }
                GraphicsConfiguration gc = w.getGraphicsConfiguration();
                double s = gc == null ? 1 : gc.getDefaultTransform().getScaleX();
                if (buf == null || s != scale) {
                    scale = s;
                    buf = new BufferedImage((int) Math.ceil(W * s), (int) Math.ceil(H * s), BufferedImage.TYPE_INT_RGB);
                }
                // смужка доходить до цілі етапу плавно, а поки етап триває, ще трохи повзе далі (не стоїть на місці)
                double since = (System.nanoTime() - stageAt) / 1e9;
                double goal = Math.min(1, target + Math.min(0.06, 0.06 * (1 - Math.exp(-since / 2.5))));
                shown += (goal - shown) * 0.12;
                double t = (System.nanoTime() - t0) / 1e9;
                Graphics2D g = buf.createGraphics();
                try {
                    g.scale(scale, scale);
                    paint(g, art, shown, t, statusFont, versionFont);
                } finally {
                    g.dispose();
                }
                Graphics wg = w.getGraphics();
                if (wg != null) {
                    try {
                        // графіка вікна вже з масштабом екрана: буфер у фізичних пікселях лягає 1:1
                        wg.drawImage(buf, 0, 0, W, H, null);
                    } finally {
                        wg.dispose();
                    }
                    Toolkit.getDefaultToolkit().sync();
                }
                Thread.sleep(33);
            }
        } catch (Throwable e) {
            log.fine("Start splash painter stopped: " + e);
        }
    }

    static void paint(Graphics2D g, BufferedImage art, double progress, double t, Font statusFont, Font versionFont) {
        // як Windows розтягує картинку launch4j (exe не знає про масштаб): плавно, щоб підміна була непомітна
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(art, 0, 0, W, H, null);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

        // рядок стану: крапки в кінці біжать (1, 2, 3), ширина рахується з трьома, щоб текст не стрибав
        String text = status;
        boolean dots = text.endsWith("...") || text.endsWith("…");
        String base = dots ? text.replaceAll("(\\.\\.\\.|…)$", "") : text;
        g.setFont(statusFont);
        FontMetrics fm = g.getFontMetrics();
        int full = fm.stringWidth(base + "...");
        int x = (W - full) / 2;
        g.setColor(new Color(196, 206, 190));
        String shownText = dots ? base + "...".substring(0, 1 + (int) (t * 2.5) % 3) : base;
        g.drawString(shownText, x, 207);

        // смужка
        int bx = 160, by = 220, bw = 160, bh = 4;
        g.setColor(new Color(58, 58, 58));
        g.fill(new RoundRectangle2D.Double(bx, by, bw, bh, bh, bh));
        double fw = Math.max(bh, bw * Math.max(0, Math.min(1, progress)));
        Shape fill = new RoundRectangle2D.Double(bx, by, fw, bh, bh, bh);
        g.setColor(new Color(102, 214, 72));
        g.fill(fill);
        // відблиск, що біжить по заповненій частині
        Shape clip = g.getClip();
        g.clip(fill);
        double hx = bx - 40 + ((t * 70) % (fw + 80));
        g.setPaint(new GradientPaint((float) hx, 0, new Color(255, 255, 255, 0), (float) (hx + 20), 0, new Color(255, 255, 255, 120), true));
        g.fill(new Rectangle((int) hx, by, 40, bh));
        g.setClip(clip);

        // версія в правому нижньому куті сірої частини
        String v = version;
        if (!v.isEmpty()) {
            g.setFont(versionFont);
            FontMetrics vm = g.getFontMetrics();
            g.setColor(new Color(112, 112, 112));
            String vt = v.startsWith("v") ? v : "v" + v;
            g.drawString(vt, 452 - vm.stringWidth(vt), 243);
        }
    }

    /** « (N ms after JVM start)», якщо JVM це знає (у вбудованій Java модуля java.management може не бути). */
    private static String sinceJvmStart() {
        try {
            Class<?> mf = Class.forName("java.lang.management.ManagementFactory");
            Object rt = mf.getMethod("getRuntimeMXBean").invoke(null);
            long start = (Long) Class.forName("java.lang.management.RuntimeMXBean").getMethod("getStartTime").invoke(rt);
            return " (" + (System.currentTimeMillis() - start) + " ms after JVM start)";
        } catch (Throwable t) {
            return "";
        }
    }
}
