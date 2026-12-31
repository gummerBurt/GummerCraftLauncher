/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.image.VolatileImage;
import java.util.ArrayList;
import java.util.List;

/**
 * 17.11.2026 (власник: «коли ти перемикаєш з віконного в повноекранний, воно взагалі скаче. Має бути плавно, як в
 * віндовсі, елементи красиво "перетікають" і масштабуються»).
 *
 * <p>Коренева панель вікна, яка при великій зміні розміру (розгорнути, відновити) перед новою розкладкою знімає
 * старий вигляд вікна і ще {@link #MS} мс показує його розтягнутим на новий розмір, плавно розчиняючи в новому. Так
 * продовжується те, що робить анімація Windows (вона теж розтягує старий кадр), і замість стрибка вигляд перетікає.
 * Малі зміни (перетягування краю) без цього. Миша проходить крізь шар (у нього немає слухачів).</p>
 */
public class MorphRootPane extends JRootPane implements OnePaint.Live {

    private static final int MS = 220;
    private static final double BIG = 0.08;

    private final Runnable beforeLayout;
    private Dimension laidOut;
    private final Overlay overlay = new Overlay();
    /** Монітор, на якому вікно розкладалось востаннє (див. {@link #movedToOtherScreen}). */
    private GraphicsDevice screen;

    public MorphRootPane(Runnable beforeLayout) {
        this.beforeLayout = beforeLayout;
        setOpaque(true);
    }

    /*
     * 23.12.2026 (гаммер: «плавність айфона з коробки»): перетікання двох готових картинок. Раніше кожен його кадр малював усе
     * вікно наживо і ще розтягував старий вигляд (без відеокарти 40-60 мс на кадр), а посеред руху приходили чіткий
     * фон, скло і перебудований чат. Тепер старий вигляд стоїть, поки новий не готовий увесь, і лише тоді тане.
     */
    private final Still was = new Still(), will = new Still();
    private boolean waiting;

    /**
     * 29.12.2026: смуга на всю ширину під вмістом ({@code BottomBar}). Для розкладки вікна це нижній відступ, тож вміст, шари
     * над ним і бокова панель рахуються без змін.
     */
    public static final int BAR = 34;
    private JComponent bar;
    private int barH;

    public void setBar(JComponent c, int h) {
        if (bar != null) remove(bar);
        bar = c;
        barH = h;
        add(c);
        revalidate();
    }

    public JComponent bar() {
        return bar;
    }

    /**
     * 31.12.2026 (гаммер: «баг зі сповіщенням»): верх нижньої смуги вікна, де лежить {@code c}, у координатах екрана; смуги
     * немає: {@code Integer.MAX_VALUE}. Меню й підказки малюються в шарі, який закінчується над смугою, тож усе, що заходить
     * нижче, було обрізано.
     */
    public static int barTop(Component c) {
        JRootPane r = SwingUtilities.getRootPane(c);
        JComponent b = r instanceof MorphRootPane ? ((MorphRootPane) r).bar : null;
        return b != null && b.isShowing() ? b.getLocationOnScreen().y : Integer.MAX_VALUE;
    }

    @Override
    public Insets getInsets() {
        Insets in = super.getInsets();
        return barH == 0 ? in : new Insets(in.top, in.left, in.bottom + barH, in.right);
    }

    @Override
    public Insets getInsets(Insets to) {
        Insets in = super.getInsets(to);
        if (barH != 0 && in != null) in.bottom += barH;
        return in;
    }

    private void placeBar() {
        if (bar == null) return;
        Insets in = super.getInsets();
        bar.setBounds(in.left, getHeight() - in.bottom - barH, getWidth() - in.left - in.right, barH);
    }

    /** Старий вигляд розтягується лише над смугою, сама смуга завжди справжня. */
    private void old(Graphics g, float a) {
        overlay.paintAt(g, a);
        if (bar == null) return;
        Graphics b = g.create(bar.getX(), bar.getY(), bar.getWidth(), bar.getHeight());
        bar.paint(b);
        b.dispose();
    }

    /** Поки перетікає, малюється лише звідси: інакше Swing малював би шари вікна наживо повз картинки. */
    @Override
    protected boolean isPaintingOrigin() {
        return overlay != null && overlay.image != null;
    }

    private void prepare(double[] f, int tries) {
        if (overlay.image == null || !isShowing()) {
            finish();
            return;
        }
        Point at = new Point(0, 0);
        if (f != null) {
            was.fraction(f[0], f[1]);
            will.fraction(f[0], f[1]);
        }
        if (tries == 0) {
            if (!was.take(this, at, g -> old(g, 1f))) {
                fade(); // без картинок: наживо, як раніше
                return;
            }
            waiting = true;
            runHeld();
            if (overlay.image == null) return;
            validate();
            shoot(at); // просить фон і скло нового розміру
        }
        if ((DevicePixels.busy() || com.gummer.launcher.FlatBackgroundPanel.glassBusy()) && tries < 25) {
            Timer t = new Timer(8, e -> prepare(f, tries + 1));
            t.setRepeats(false);
            t.start();
            return;
        }
        Backdrop.refreshNow(SwingUtilities.getWindowAncestor(this));
        shoot(at);
        waiting = false;
        fade();
    }

    private void shoot(Point at) {
        overlay.off = true;
        try {
            will.take(this, at, g -> super.paint(g));
        } finally {
            overlay.off = false;
        }
    }

    private void fade() {
        Pacer.startOn("morph", overlay, () -> {
            if (overlay.step()) return true;
            finish();
            return false;
        }, this, null);
    }

    private void finish() {
        waiting = false;
        was.drop();
        will.drop();
        overlay.stop();
        runHeld(); // перетікання не відбулось
    }

    /** Старий вигляд ще перетікає в новий. */
    static boolean fading(Component c) {
        return c instanceof MorphRootPane && ((MorphRootPane) c).overlay.image != null;
    }

    private static final boolean DEBUG = Boolean.getBoolean("gummer.morphDebug");

    private static void log(String m) {
        if (DEBUG) System.out.println("MORPH " + System.nanoTime() / 1000000 % 100000 + " " + m);
    }

    /**
     * Перший кадр після зміни розміру: лише розтягнутий старий вигляд (~30 мс), без справжнього вмісту, бо його перше
     * малювання нового розміру буває до 0.1 с, і Windows тим часом показувала б старий кадр обрізаним. Справжній вміст
     * малюється наступним кадром, і з нього починається розчинення.
     */
    @Override
    public void paint(Graphics g) {
        live = OnePaint.fraction(this, g, live);
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof RootPaneContainer && w.isShowing() && ((RootPaneContainer) w).getRootPane() == this) {
            Insets in = w.getInsets();
            int ew = w.getWidth() - in.left - in.right, eh = w.getHeight() - in.top - in.bottom;
            if (Math.abs(ew - getWidth()) > 2 || Math.abs(eh - getHeight()) > 2) {
                // вікно вже нового розміру, а розкладка ще стара (Java спершу перемальовує, потім розкладає): ~60 мс
                // старого великого вигляду, обрізаного вікном. Розкладаємо одразу, і цей кадр стає першим кадром переходу.
                w.invalidate();
                w.validate();
            }
        }
        if (overlay.holding) {
            overlay.holding = false;
            old(g, 1.0F);
            double[] f = Still.fractionOf(g);
            SwingUtilities.invokeLater(() -> prepare(f, 0));
            return;
        }
        if (was.ready() && (waiting || will.ready())) {
            if (waiting ? was.draw(g, this, 1f) : was.drawWith(will, g, this, 1f - overlay.fadeNow())) return;
        }
        super.paint(g);
    }

    /** Частка пікселя, з якою Swing малює це вікно; null: ще не малював. */
    @Override
    public double[] fraction() {
        return live;
    }

    private double[] live;

    @Override
    public void doLayout() {
        Dimension now = getSize();
        if (DEBUG) log("doLayout " + laidOut + " -> " + now + " showing=" + isShowing());
        boolean otherScreen = movedToOtherScreen();
        if (otherScreen) finish(); // знімок лежить у пам'яті попереднього монітора
        if (big(laidOut == null ? now : laidOut, now)) finish(); // розмір змінився посеред попереднього перетікання
        if (!otherScreen && !LookTheme.LITE && laidOut != null && now.width > 0 && now.height > 0 && isShowing() && big(laidOut, now)) {
            overlay.start(snapshot(laidOut));
            log("snapshot done");
        }
        if (beforeLayout != null) beforeLayout.run();
        super.doLayout();
        placeBar();
        if (overlay.getParent() != getLayeredPane()) getLayeredPane().add(overlay, JLayeredPane.DRAG_LAYER);
        overlay.setBounds(0, 0, getLayeredPane().getWidth(), getLayeredPane().getHeight());
        if (now.width > 0 && now.height > 0) laidOut = now;
    }

    /**
     * 19.12.2026, тест гаммера (67): «якщо лаунчер переносити з монітора на монітор, і змінювати повноекранний/віконний,
     * лаунчер рано чи пізно зависне». Так і було: у кожного монітора свій пристрій Direct3D. Java посеред малювання вже
     * нового розміру (див. {@link #paint}) ще тримала поверхню вікна на старому, а знімок відкривав новий, і обидва потоки
     * (AWT-Windows у D3DSurfaceData.initFlipBackbuffer, Swing у D3DRenderQueue.flushBuffer) чекали вічно. Проба: зависання
     * на 2-5 перенесенні щоразу. Тому перша розкладка на іншому моніторі без перетікання, далі як завжди. Це лише
     * найчастіший поштовх: повністю вада зникає з {@code JavaSecurity.launcherD3dForScreens} (з другого запуску).
     */
    /**
     * 23.12.2026: повільна перебудова під нову ширину (чат, колонка онлайну). Коли вікно саме міняє розмір, вона робиться після
     * першого кадру зі старим розтягнутим виглядом і до знімка нового: ні затримки перед кадром, ні стрибка посеред перетікання.
     *
     * @return false: вікно не перетікає, перебудовувати як завжди
     */
    public static boolean underOldLook(Component c, Runnable rebuild) {
        JRootPane r = SwingUtilities.getRootPane(c);
        if (!(r instanceof MorphRootPane) || !((MorphRootPane) r).overlay.holding) return false;
        List<Runnable> held = ((MorphRootPane) r).held;
        if (!held.contains(rebuild)) held.add(rebuild);
        return true;
    }

    private final List<Runnable> held = new ArrayList<Runnable>();

    private void runHeld() {
        List<Runnable> now = new ArrayList<Runnable>(held);
        held.clear();
        for (Runnable r : now) r.run();
    }

    private boolean movedToOtherScreen() {
        GraphicsConfiguration gc = getGraphicsConfiguration();
        GraphicsDevice now = gc == null ? null : gc.getDevice(), was = screen;
        if (now != null) screen = now;
        return was != null && now != null && was != now;
    }

    private static boolean big(Dimension a, Dimension b) {
        return Math.abs(a.width - b.width) > a.width * BIG || Math.abs(a.height - b.height) > a.height * BIG;
    }

    /**
     * Старий вигляд (розкладка ще стара) у пікселях екрана. У апаратну картинку (VolatileImage, як буфер самого Swing):
     * у звичайну BufferedImage напівпрозоре скло, градієнти і великі картинки малювались програмно, ~100-160 мс.
     */
    private VolatileImage snapshot(Dimension size) {
        try {
            GraphicsConfiguration gc = getGraphicsConfiguration();
            if (gc == null) return null;
            JLayeredPane lp = getLayeredPane();
            int w = Math.min(size.width, lp.getWidth()), h = Math.min(size.height, lp.getHeight());
            if (w <= 0 || h <= 0) return null;
            VolatileImage img = gc.createCompatibleVolatileImage(w, h); // логічний розмір: масштаб екрана картинка має сама (19.12.2026, раніше двічі)
            if (img.validate(gc) == VolatileImage.IMAGE_INCOMPATIBLE) return null;
            Graphics2D g = img.createGraphics();
            g.setClip(0, 0, w, h);
            overlay.setVisible(false);
            lp.paint(g);
            g.dispose();
            return img.contentsLost() ? null : img;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class Overlay extends JComponent {
        private VolatileImage image;
        private long start;
        /** Вікно саме знімається в картинку нового вигляду: себе не малювати. */
        private boolean off;
        boolean holding;

        Overlay() {
            setOpaque(false);
            setVisible(false);
        }

        void start(VolatileImage img) {
            if (img == null) return;
            image = img;
            start = 0; // відлік з першого кадру зі справжнім вмістом
            holding = true;
            setVisible(true);
            repaint();
        }

        private void stop() {
            Pacer.stop(this);
            if (image != null) image.flush();
            image = null;
            holding = false;
            setVisible(false);
        }

        private boolean step() {
            if (image == null) return false;
            if (start == 0 || alpha() > 0) return true;
            stop();
            return false;
        }

        /** Частка старого вигляду в цьому кадрі; перший кадр починає відлік. */
        private float fadeNow() {
            if (start == 0) start = System.nanoTime();
            return alpha();
        }

        private float alpha() {
            if (start == 0) return 1;
            double t = (System.nanoTime() - start) / 1e6 / MS;
            if (t >= 1) return 0;
            return (float) (1 - t * t * (3 - 2 * t)); // плавно на початку і в кінці
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (off || image == null) return;
            paintAt(g, fadeNow());
        }

        /** Старий вигляд, розтягнутий на весь шар (як розтягує Windows), з прозорістю a. */
        void paintAt(Graphics g, float a) {
            VolatileImage img = image;
            if (img == null || a <= 0) return;
            if (img.contentsLost()) {
                stop();
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                g2.drawImage(img, 0, 0, getWidth(), getHeight(), null);
            } finally {
                g2.dispose();
            }
        }
    }
}
