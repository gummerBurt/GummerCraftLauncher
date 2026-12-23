/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;

/**
 * 16.11.2026: «скло» для вікон у вигляді Liquid Glass. Знімок головного вікна в момент відкриття діалогу,
 * зменшений і сильно розмитий, малюється під діалогом рівно там, де під ним лежить головне вікно (як справжнє
 * матове скло), зверху темний шар, щоб текст читався. Де діалог виходить за межі головного вікна, просто темне тло.
 *
 * <p>Знімок один раз на відкриття (дешево: вікно 1/4 розміру, три проходи розмиття), далі лише малюється.</p>
 */
public final class Backdrop extends JPanel {

    private static final int SCALE = 4;

    private final Window dialog;
    private final Window owner;
    private BufferedImage blur;
    private Point ownerAt;

    private Backdrop(Window dialog, Window owner, BufferedImage blur, Point ownerAt) {
        super(new BorderLayout());
        this.dialog = dialog;
        this.owner = owner;
        this.blur = blur;
        this.ownerAt = ownerAt;
        setOpaque(true);
        setBackground(LookTheme.GLASS.bg);
        snapVersion = ownerVersion;
        /*
         * 19.12.2026, тест гаммера (3): «аккаунт ліквід глас, позаду бекграунд, перемикаю збірку - бекграунд лишається з
         * попередньої збірки, таке вже було під іншим вікном». Вікно акаунта (і «Керування») будуються наперед і потім
         * лише ховаються, а скло знімалось один раз. Тепер при кожному показі, якщо фон головного вікна відтоді мінявся.
         */
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && snapVersion != ownerVersion) {
                refresh(false);
            }
        });
        dialog.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                repaint();
            }
        });
    }

    /**
     * Огорнути вміст діалогу склом. Вміст (панелі, прокрутки) стає прозорим, поля вводу лишаються зі своїм тлом.
     * Без головного вікна чи без знімка: просто темне тло.
     */
    public static void install(RootPaneContainer dialog, Window owner) {
        // 22.12.2026 (гаммер: «я бачу крізь неї "аккаунт гк" але там де аккаунта гк нема - чорнота»): вікно, відкрите з іншого
        // вікна, брало скло з нього. Скло всіх вікон тепер з головного, скільки б вікон не було між ними
        while (owner instanceof Dialog && owner.getOwner() instanceof RootPaneContainer && owner.getOwner().isShowing()) owner = owner.getOwner();
        Window dw = (Window) dialog;
        BufferedImage img = null;
        Point at = null;
        if (owner instanceof RootPaneContainer && owner.isShowing() && owner.getWidth() > 0 && owner.getHeight() > 0) {
            try {
                img = snapshot(((RootPaneContainer) owner).getRootPane());
                at = ((RootPaneContainer) owner).getRootPane().getLocationOnScreen();
            } catch (RuntimeException e) {
                img = null;
            }
        }
        watch(owner);
        Container old = dialog.getContentPane();
        Backdrop b = new Backdrop(dw, owner, img, at);
        dialog.setContentPane(b);
        b.add(old, BorderLayout.CENTER);
        clearOpaque(old);
    }

    /**
     * 17.12.2026 (тест 1.46, гаммер: клацаю між збірками з відкритим «Керуванням», а «позаду керування збіркою
     * залишається частина бекграунду збірки, де я відкрив керування»): знімок робився один раз, коли фон нової
     * збірки ще не встиг з'явитись. Головне вікно змінило фон: скло всіх його відкритих вікон знімається заново.
     */
    public static void ownerChanged(Component inOwner) {
        ownerChanged(inOwner, true);
    }

    private static void ownerChanged(Component inOwner, boolean fade) {
        Window w = inOwner == null ? null : SwingUtilities.getWindowAncestor(inOwner);
        if (w == null || LookTheme.LITE) return;
        ownerVersion++;
        // 19.12.2026: і ще раз, коли нове тло точно домальоване (якісна картинка рахується у фоні, перехід 240 мс):
        // перший знімок міг потрапити на тимчасову картинку чи ще стару збірку
        final java.lang.ref.WeakReference<Window> ref = new java.lang.ref.WeakReference<Window>(w);
        if (again == null) {
            again = new Timer(FADE_MS + 300, e -> {
                Window o = againOwner == null ? null : againOwner.get();
                if (o == null || !o.isShowing()) return;
                for (Runnable r : ownerListeners) r.run();
                refreshOwned(o, true);
            });
            again.setRepeats(false);
        }
        againOwner = ref;
        again.restart();
        for (Runnable r : ownerListeners) r.run();
        refreshOwned(w, fade);
    }

    private static boolean instant;

    /** Скло просять перезняти негайно, без таймерів і перетікання (перемикання теми). */
    public static boolean instant() {
        return instant;
    }

    /** 22.12.2026: перемкнули світлу чи темну тему: нове скло всім вікнам {@code w} і панелі в ту ж мить. Потік Swing. */
    static void themeChanged(Window w) {
        if (LookTheme.LITE) return;
        ownerVersion++;
        instant = true;
        try {
            for (Runnable r : ownerListeners) r.run();
            refreshOwned(w, false);
        } finally {
            instant = false;
        }
    }

    private static void refreshOwned(Window w, boolean fade) {
        for (Window d : w.getOwnedWindows()) {
            if (d.isShowing() && d instanceof RootPaneContainer && ((RootPaneContainer) d).getContentPane() instanceof Backdrop) {
                ((Backdrop) ((RootPaneContainer) d).getContentPane()).refresh(fade);
            }
            refreshOwned(d, fade); // вікна, відкриті з вікон: їхнє скло теж з головного
        }
    }

    /*
     * 19.12.2026 (гаммер: «шторку відкривали в повноекранці та перейшли в віконку, під ліквід гласом залишається стара
     * частина бекграунду»; «ти знову фіксиш все тільки в одному місці»). Скло це знімок вікна, тож новий розмір вікна
     * означає новий знімок для ВСІХ, хто його має: шторка чату дивилась лише на висоту, а «Мій акаунт», «Керування» та
     * інші вікна не дивились зовсім. Тут одне місце на всіх: розмір вмісту або монітор (масштаб) змінились.
     */
    public static void watch(Window w) {
        if (!(w instanceof RootPaneContainer)) return;
        final JRootPane root = ((RootPaneContainer) w).getRootPane();
        if (root.getClientProperty("gc.glassWatch") != null) return;
        root.putClientProperty("gc.glassWatch", Boolean.TRUE);
        // поки край вікна тягнуть, скло оновлюється раз на 80 мс, а після зупинки ще раз (фон під новий розмір
        // масштабується у фоновому потоці)
        final Timer soon = new Timer(80, e -> ownerChanged(root, false));
        soon.setRepeats(false);
        root.addComponentListener(new ComponentAdapter() {
            private Dimension was = root.getSize();

            @Override
            public void componentResized(ComponentEvent e) {
                if (root.getSize().equals(was)) return;
                was = root.getSize();
                if (!soon.isRunning()) soon.start();
            }
        });
        w.addPropertyChangeListener("graphicsConfiguration", e -> {
            if (!soon.isRunning()) soon.start();
        });
    }

    /** Скільки разів мінявся фон головного вікна; скло знімалось при {@link #snapVersion}. */
    private static int ownerVersion;
    private int snapVersion;
    private static Timer again;
    private static java.lang.ref.WeakReference<Window> againOwner;

    private static final java.util.List<Runnable> ownerListeners = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    /** 18.12.2026: фон головного вікна змінився (скло панелі «Спільнота»). Потік Swing. */
    public static void addOwnerListener(Runnable r) {
        ownerListeners.add(r);
    }

    public static void removeOwnerListener(Runnable r) {
        ownerListeners.remove(r);
    }

    /**
     * 18.12.2026: те саме скло, що під вікнами, для шматка {@code area} самого вмісту {@code content} (панель, яка лежить
     * поверх головного вікна). Готова картинка у фізичних пікселях або null.
     */
    public static BufferedImage glass(JComponent content, Rectangle area, double ds) {
        if (LookTheme.LITE || area.width <= 0 || area.height <= 0 || content.getWidth() <= 0 || content.getHeight() <= 0) return null;
        // 19.12.2026: малюється і розмивається лише потрібна смуга (з запасом на розмиття), а не все вікно: скло панелі
        // чатів знімається на кожному переході фону. Клітинки ті самі, що в повному знімку, тож картинка та сама
        int cells = content.getWidth() / SCALE, rows = content.getHeight() / SCALE;
        int cx = Math.max(0, Math.min(cells - 1, area.x / SCALE - 2)), cy = Math.max(0, Math.min(rows - 1, area.y / SCALE - 2));
        int cw = Math.max(1, Math.min(cells, (area.x + area.width) / SCALE + 3) - cx), ch = Math.max(1, Math.min(rows, (area.y + area.height) / SCALE + 3) - cy);
        BufferedImage b = snapshot(content, cx, cy, cw, ch);
        BufferedImage out = new BufferedImage(DevicePixels.px(area.width, ds), DevicePixels.px(area.height, ds), BufferedImage.TYPE_INT_RGB);
        DevicePixels.strips(out, g -> {
            g.scale(ds, ds);
            tint(g, b, cx * SCALE - area.x, cy * SCALE - area.y, area.width, area.height);
        });
        return out;
    }

    private void refresh(boolean fade) {
        if (!(owner instanceof RootPaneContainer) || !owner.isShowing() || owner.getWidth() <= 0) return;
        snapVersion = ownerVersion;
        try {
            JRootPane root = ((RootPaneContainer) owner).getRootPane();
            blur = snapshot(root);
            ownerAt = root.getLocationOnScreen();
        } catch (RuntimeException e) {
            return;
        }
        // 17.12.2026 (тест 1.46, гаммер: «під склом перемальовується з затримкою»): нове скло перетікає з попереднього
        // одночасно з фоном головного вікна (знімок уже з кінцевим фоном, див. FlatBackgroundPanel.showPack)
        from = fade ? composed : null; // при показі вікна одразу нове, без перетікання
        fromStart = System.currentTimeMillis();
        composed = null;
        stills.end();
        fadeNew = from != null && !LookTheme.LITE;
        if (fadeNew) Pacer.start("dialog-glass", this, this::fadeStep);
        else Pacer.stop(this);
        repaint();
    }

    /** Тривалість перетікання скла: як перехід фону головного вікна. */
    public static final int FADE_MS = 240;
    private BufferedImage from;
    private long fromStart;

    // 19.12.2026 (гаммер: «роби всі»): кадри з точним кроком монітора (Pacer) і з двох готових картинок вікна (Stills), а не
    // таймером Swing раз на ~15,6 мс з малюванням усього вікна щоразу
    private boolean fadeStep() {
        if (fadeNew) {
            fadeNew = false;
            stills.begin(() -> fadeAt = 0f, () -> fadeAt = 1f, () -> fadeAt = -1f, false);
            fromStart = System.currentTimeMillis();
        }
        float t = (System.currentTimeMillis() - fromStart) / (float) FADE_MS;
        if (t >= 1f || from == null) {
            from = null;
            stills.end();
            return false;
        }
        stills.alpha(t);
        return true;
    }

    private boolean fadeNew;
    /** Частка переходу, поки знімаються картинки; -1: за часом. */
    private float fadeAt = -1f;

    private final Stills stills = new Stills(this, g -> super.paint(g));

    @Override
    public void paint(Graphics g) {
        if (stills == null || !stills.paint(g)) super.paint(g);
    }

    /** Прибрати непрозорість з панелей і прокруток (поля, кнопки, списки лишаються). */
    public static void clearOpaque(Component c) {
        if (c instanceof JPanel || c instanceof JScrollPane || c instanceof JViewport || c instanceof JTabbedPane
                || c instanceof JLayeredPane) {
            ((JComponent) c).setOpaque(false);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) clearOpaque(k);
        }
    }

    private static BufferedImage snapshot(JComponent root) {
        return snapshot(root, 0, 0, Math.max(1, root.getWidth() / SCALE), Math.max(1, root.getHeight() / SCALE));
    }

    /** Розмитий знімок частини root: клітинки SCALE x SCALE від (cx, cy), w x h штук. */
    private static BufferedImage snapshot(JComponent root, int cx, int cy, int w, int h) {
        // поле на розмиття, щоб краї не темніли
        int pad = 8;
        BufferedImage small = new BufferedImage(w + pad * 2, h + pad * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        g.setColor(LookTheme.GLASS.bg);
        g.fillRect(0, 0, small.getWidth(), small.getHeight());
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
        g.translate(pad - cx, pad - cy);
        g.scale(1.0 / SCALE, 1.0 / SCALE);
        Stills.real(() -> root.paint(g)); // 19.12.2026: посеред переходу сторінки теж справжнє вікно, а не його картинка
        g.dispose();
        BufferedImage out = small;
        float[] k = new float[25];
        java.util.Arrays.fill(k, 1f / 25f);
        ConvolveOp op = new ConvolveOp(new Kernel(5, 5, k), ConvolveOp.EDGE_NO_OP, null);
        for (int i = 0; i < 3; i++) out = op.filter(out, null);
        return out.getSubimage(pad, pad, w, h);
    }

    /**
     * 17.11.2026: готове тло (розмиття, темний шар, відблиск) у фізичних пікселях. Раніше на кожен кадр прокрутки
     * знімок розтягувався вчетверо і зверху лягали два напівпрозорі шари на все вікно; тепер кадр це одне копіювання.
     * Перебудовується лише коли вікно зсунули чи змінили розмір або масштаб.
     */
    private BufferedImage composed;
    private java.util.List<Object> composedKey;

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            int w = getWidth(), h = getHeight();
            double ds = DevicePixels.scale(g2);
            int pw = DevicePixels.px(w, ds), ph = DevicePixels.px(h, ds);
            int dx = 0, dy = 0;
            boolean withBlur = !LookTheme.LITE && blur != null && ownerAt != null && isShowing();
            if (withBlur) {
                Point me = getLocationOnScreen();
                dx = ownerAt.x - me.x;
                dy = ownerAt.y - me.y;
            }
            java.util.List<Object> key = java.util.Arrays.<Object>asList(pw, ph, ds, dx, dy, withBlur);
            if (composed == null || !key.equals(composedKey)) {
                composed = compose(pw, ph, ds, w, h, withBlur, dx, dy);
                composedKey = key;
            }
            DevicePixels.draw(g2, composed, 0, 0, w, h);
            BufferedImage old = from;
            if (old != null) {
                float left = 1f - (fadeAt >= 0f ? fadeAt : Math.min(1f, (System.currentTimeMillis() - fromStart) / (float) FADE_MS));
                if (left > 0f) {
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, left));
                    DevicePixels.draw(g2, old, 0, 0, w, h);
                }
            }
        } finally {
            g2.dispose();
        }
    }

    private BufferedImage compose(int pw, int ph, double ds, int w, int h, boolean withBlur, int dx, int dy) {
        BufferedImage out = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
        final Color base = getBackground();
        final BufferedImage under = withBlur ? blur : null;
        DevicePixels.strips(out, g2 -> {
            g2.scale(ds, ds);
            g2.setColor(base);
            g2.fillRect(0, 0, w + 1, h + 1);
            tint(g2, under, dx, dy, w, h);
        });
        return out;
    }

    private static void tint(Graphics2D g2, BufferedImage blur, int dx, int dy, int w, int h) {
        if (blur != null) {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(blur, dx, dy, blur.getWidth() * SCALE, blur.getHeight() * SCALE, null);
        }
        // темний шар і легкий відблиск згори
        g2.setColor(new Color(10, 12, 15, LookTheme.dark() ? 214 : 168));
        g2.fillRect(0, 0, w + 1, h + 1);
        g2.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 16), 0, Math.min(h, 160), new Color(255, 255, 255, 0)));
        g2.fillRect(0, 0, w + 1, Math.min(h, 160));
    }
}
