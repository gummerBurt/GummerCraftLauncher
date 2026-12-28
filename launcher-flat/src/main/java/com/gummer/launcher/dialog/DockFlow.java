/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 20.12.2026 (гаммер: «воно має під це добре адаптовуватись»): список, який у широкій панелі стає сіткою. Стовпців
 * стільки, скільки влазить карток завширшки {@code cell}; рядки з позначкою {@link #full} завжди на всю ширину. Висота
 * рядка за найвищою карткою в ньому.
 */
final class DockFlow extends CommunityDock.Rows {

    /** Висота залежить від ширини (текст, картинка 16:9). */
    interface Tall {
        int heightFor(int width);
    }

    /**
     * 22.12.2026 (гаммер: «налаштувати вікно зі списком інтерфейсів/схематик ітд плитки по 2-3 в ряд або список»): картка, для
     * якої діє вибір гравця ({@link #view}). Решта груп («Грають друзі») розкладаються як завжди.
     */
    interface Card extends Tall {
    }

    /** Плитки за шириною панелі; список; числа 2 і 3: стільки плиток у ряду. */
    static final int AUTO = 0, LIST = 1;
    /** Вужчою плитка не буває: у вузькій панелі замість трьох у ряду стають дві. */
    static final int LEAST = 130;
    private int view = AUTO;

    void view(int v) {
        if (v == view) return;
        view = v;
        revalidate();
        repaint();
    }

    int view() {
        return view;
    }

    /** Збережений вибір гравця. */
    static int saved(String pref, int usual) {
        try {
            int v = Integer.parseInt(com.gummer.launcher.prefs.LauncherPrefs.getString(pref, ""));
            return v >= AUTO && v <= 3 ? v : usual;
        } catch (NumberFormatException e) {
            return usual;
        }
    }

    /** Пункти вибору в меню кнопки над списком. {@code auto}: чи є «за шириною панелі». */
    static void menu(JPopupMenu m, boolean auto, int now, java.util.function.IntConsumer pick) {
        String[] keys = {"auto", "list", "two", "three"};
        for (final int v : new int[]{AUTO, 2, 3, LIST}) {
            if (v == AUTO && !auto) continue;
            JMenuItem i = DockUi.item(m, new Glyph(v, v == now), com.skcraft.launcher.util.SharedLocale.tr("community.view." + keys[v]), () -> pick.accept(v));
            if (v == now) i.setFont(Fonts.derive(i.getFont(), Font.BOLD));
        }
    }

    /** Значок розкладки: рядки чи плитки; вибрана зелена. */
    private static final class Glyph implements Icon {
        private final int view;
        private final boolean on;

        Glyph(int view, boolean on) {
            this.view = view;
            this.on = on;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(on ? com.gummer.launcher.look.LookTheme.palette().accentText : com.gummer.launcher.look.LookTheme.palette().text2);
            if (view == LIST) {
                for (int r = 0; r < 3; r++) {
                    g.fillRoundRect(x + 1, y + 2 + r * 5, 4, 4, 2, 2);
                    g.fillRoundRect(x + 7, y + 3 + r * 5, 10, 2, 2, 2);
                }
            } else if (view == AUTO) {
                g.fillRoundRect(x + 1, y + 2, 16, 8, 3, 3);
                g.fillRoundRect(x + 1, y + 12, 16, 4, 3, 3);
            } else {
                int w = view == 2 ? 7 : 4;
                for (int r = 0; r < 2; r++) for (int k = 0; k < view; k++) g.fillRoundRect(x + 1 + k * (w + 2), y + 2 + r * 8, w, 6, 3, 3);
            }
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 18;
        }

        @Override
        public int getIconHeight() {
            return 18;
        }
    }

    private static final String FULL = "gc.flowFull";

    static <T extends JComponent> T full(T c) {
        c.putClientProperty(FULL, Boolean.TRUE);
        return c;
    }

    private static final String FEW = "gc.flowFew";

    /** 22.12.2026: коли таких карток у групі мало, вони ділять усю ширину (не більш ніж навпіл), а не тиснуться в першому стовпці. */
    static <T extends JComponent> T few(T c) {
        c.putClientProperty(FEW, Boolean.TRUE);
        return c;
    }

    private static final String ROOMY = "gc.flowRoomy";

    /** 23.12.2026: у групі з такою карткою колонки не вужчі за {@code least}: у двох вузьких «Світ відкритий: адреса» обрізалось. */
    static <T extends JComponent> T roomy(T c, int least) {
        c.putClientProperty(ROOMY, least);
        return c;
    }

    private final int cell, gap, side;

    /** {@code cell}: найвужча картка, {@code gap}: між картками, {@code side}: поля зліва і справа. */
    DockFlow(int cell, int gap, int side) {
        this.cell = cell;
        this.gap = gap;
        this.side = side;
        setLayout(new Grid());
    }

    // ------------------------------------------------------------------ три крапки, доки картинки не готові (22.12.2026)

    /** Довше не чекати: повільний інтернет не має ховати вже отримані назви. */
    private static final int LONGEST = 6000;
    /** Висота місця під крапками, як у {@link DockUi.Dots}. */
    private static final int DOTS_H = 96;
    private List<BooleanSupplier> waits;
    private final List<BooleanSupplier> holds = new ArrayList<BooleanSupplier>();
    private long since;
    private int seenW;
    private final Timer gate = new Timer(40, e -> tick());

    /**
     * Після трьох крапок рядки з'являються, щойно готові всі картинки, які видно на екрані; доти крапки йдуть далі.
     * Одне місце на всі розділи: публікації, скріни, обговорення, новини, лоббі, стрічка, люди.
     */
    @Override
    void show(List<? extends Component> rows) {
        boolean dots = false;
        for (Component c : rows) if (c instanceof DockUi.Dots) dots = true;
        boolean first = fresh || getComponentCount() == 0 || getComponentCount() == 1 && getComponent(0) instanceof DockUi.Dots;
        boolean wait = !dots && (gated() || first && isShowing());
        fresh = false;
        if (wait && !gated()) since = System.currentTimeMillis();
        waits = null;
        super.show(rows);
        if (wait) {
            gate.start();
            settle();
        } else {
            gate.stop();
            holds.clear();
        }
        tail();
        opened();
    }

    private boolean fresh;

    /**
     * 23.12.2026: наступний {@link #show} це інший список (вкладка з пам'яті), а не ще рядки до цього. Інакше ворота
     * не чекали на картинки, і вони з'являлись на плитках уже на очах.
     */
    void fresh() {
        fresh = true;
    }

    private Component tail;
    private boolean tailOn;

    /** 23.12.2026: рядок «Написати» під списком з'являється разом з вмістом, а не раніше за нього, поки ще йдуть крапки. */
    void tail(Component c, boolean on) {
        tail = c;
        tailOn = on;
        tail();
    }

    private void tail() {
        if (tail == null) return;
        boolean v = tailOn && !gated() && getComponentCount() > 0 && !(getComponent(0) instanceof DockUi.Dots);
        if (tail.isVisible() != v) tail.setVisible(v);
    }

    /**
     * Крапки не ховати і доти, доки {@code done} не скаже «готово» (ще один запит, що додасть рядки). Кличеться перед
     * {@link #show}, бо коли все вже є, список відкривається одразу.
     */
    void hold(BooleanSupplier done) {
        holds.add(done);
    }

    /*
     * 23.12.2026 (гаммер: «НІДЕ немає НІЧОГО з'являтись на очах»): розділ відкрили, а показане застаріло і його саме
     * перепитують. Раніше старий список за мить мінявся новим на очах; тепер до відповіді крапки.
     */
    void await(BooleanSupplier done) {
        if (!gated()) since = System.currentTimeMillis();
        waits = null;
        holds.add(done);
        gate.start();
        revalidate();
        repaint();
    }

    /** Розділ щойно на екрані, вміст у нього вже є: якщо картинки, які видно, ще їдуть, до них крапки. */
    void recheck() {
        if (gated() || !isShowing() || getComponentCount() == 0 || getComponent(0) instanceof DockUi.Dots) return;
        port().validate();
        if (getWidth() <= 0 || Loads.of(this::rehearse).isEmpty()) return;
        since = System.currentTimeMillis();
        waits = null;
        gate.start();
        port().validate();
    }

    /** Те саме для всіх списків під {@code c}. */
    static void recheckAll(Container c) {
        for (Component k : c.getComponents()) {
            if (!k.isVisible()) continue;
            if (k instanceof DockFlow) ((DockFlow) k).recheck();
            else if (k instanceof Container) recheckAll((Container) k);
        }
    }

    /** Розділ ще не на екрані, але вміст уже є: картинки, які він покаже, прочитати зараз. */
    void warm() {
        if (gated() || getComponentCount() == 0 || getComponent(0) instanceof DockUi.Dots) return;
        port().validate();
        if (getWidth() > 0) Loads.patiently(this::rehearse);
    }

    private Container port() {
        Container sp = SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
        return sp == null ? this : sp;
    }

    /** Усе вже готове: список одразу, до першого кадру, без миготіння крапок. */
    private void settle() {
        if (!isShowing()) return;
        port().validate();
        if (getWidth() <= 0) return;
        for (BooleanSupplier b : holds) if (!b.getAsBoolean()) return;
        seenW = getWidth();
        waits = Loads.of(this::rehearse);
        if (!waits.isEmpty()) return;
        open();
        port().validate();
    }

    boolean gated() {
        return gate.isRunning();
    }

    private void open() {
        gate.stop();
        holds.clear();
        waits = null;
        tail();
        revalidate();
        repaint();
        opened();
    }

    private Runnable after;

    /** Один раз, щойно замість крапок стануть рядки (28.12.2026: прокрутка до останнього коментаря). */
    void whenOpen(Runnable r) {
        after = r;
        opened();
    }

    private void opened() {
        if (after == null || gated()) return;
        Runnable r = after;
        after = null;
        r.run();
    }

    private void tick() {
        if (!isShowing() || System.currentTimeMillis() - since > LONGEST) {
            open();
            return;
        }
        repaint();
        if (!isValid() || getWidth() <= 0) return;
        for (BooleanSupplier b : holds) if (!b.getAsBoolean()) return;
        if (waits != null && seenW == getWidth()) for (BooleanSupplier b : waits) if (!b.getAsBoolean()) return;
        // усе попереднє прийшло (або ще не дивились): ще раз намалювати, чи не просить хтось нового
        seenW = getWidth();
        waits = Loads.patiently(this::rehearse);
        if (waits.isEmpty()) open();
    }

    private static java.lang.ref.SoftReference<java.awt.image.BufferedImage> unseen = new java.lang.ref.SoftReference<java.awt.image.BufferedImage>(null);

    /** Картки, які влізуть на екран, у невидиму картинку того ж масштабу. */
    private void rehearse() {
        Container port = getParent();
        int w = getWidth(), h = port instanceof JViewport ? port.getHeight() : getHeight();
        if (w <= 0 || h <= 0) return;
        double ds = getGraphicsConfiguration() == null ? 1 : getGraphicsConfiguration().getDefaultTransform().getScaleX();
        // 23.12.2026: картинку ніхто не бачить, тож одна на всі розділи (нова на 10+ МБ кожного разу це 5-17 мс)
        int pw = (int) Math.ceil(w * ds), ph = (int) Math.ceil(h * ds);
        java.awt.image.BufferedImage img = unseen.get();
        if (img == null || img.getWidth() < pw || img.getHeight() < ph) {
            img = new java.awt.image.BufferedImage(pw, ph, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            unseen = new java.lang.ref.SoftReference<java.awt.image.BufferedImage>(img);
        }
        Graphics2D g = img.createGraphics();
        try {
            g.scale(ds, ds);
            g.setClip(0, 0, w, h);
            g.setFont(getFont());
            super.paintChildren(g);
        } finally {
            g.dispose();
        }
    }

    @Override
    protected void paintChildren(Graphics g) {
        if (gated()) DockUi.Dots.draw(g, getWidth(), DOTS_H);
        else super.paintChildren(g);
    }

    /** Під крапками ще не можна клацнути невидиму картку. */
    @Override
    public boolean contains(int x, int y) {
        return !gated() && super.contains(x, y);
    }

    private final class Grid implements LayoutManager {
        @Override
        public void addLayoutComponent(String name, Component c) {
        }

        @Override
        public void removeLayoutComponent(Component c) {
        }

        @Override
        public Dimension preferredLayoutSize(Container p) {
            int w = p.getParent() instanceof JViewport && p.getParent().getWidth() > 0 ? p.getParent().getWidth() : p.getWidth();
            if (gated()) return new Dimension(cell, DOTS_H);
            int h = scrolled(p);
            return new Dimension(cell, h >= 0 ? h : run(p, w > 0 ? w : cell + 2 * side, false));
        }

        /**
         * 22.12.2026 (гаммер: «Інтерфейси - по 3 плитки в ряд - клацнув на одну - список почав "відбувати"»): смуга
         * прокрутки забирає ширину, вужчі плитки 16:9 нижчі (а замість трьох у ряду могли стати дві), усе влазить без
         * смуги, вона зникає, плитки знову ширші і не влазять, і так без кінця. Тому чи потрібна смуга, вирішує лише
         * ширина без неї, а не те, чи є вона зараз: відповідь для тих самих розмірів завжди одна. -1: списку немає в прокрутці.
         */
        private int scrolled(Container p) {
            JScrollPane sp = p.getParent() instanceof JViewport && p.getParent().getParent() instanceof JScrollPane ? (JScrollPane) p.getParent().getParent() : null;
            if (sp == null || sp.getWidth() <= 0 || sp.getVerticalScrollBarPolicy() != ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED) return -1;
            Insets in = sp.getInsets();
            int w = sp.getWidth() - in.left - in.right, seen = sp.getHeight() - in.top - in.bottom;
            int h = run(p, w, false);
            return h <= seen ? h : Math.max(seen + 1, run(p, w - sp.getVerticalScrollBar().getPreferredSize().width, false));
        }

        @Override
        public Dimension minimumLayoutSize(Container p) {
            return new Dimension(0, 0);
        }

        @Override
        public void layoutContainer(Container p) {
            int h = run(p, p.getWidth(), true);
            // висоту рахували для іншої ширини (смуга прокрутки з'явилась чи зникла): ще раз
            if (!gated() && p.getHeight() < h && p.getParent() instanceof JViewport && p.getHeight() < preferredLayoutSize(p).height) SwingUtilities.invokeLater(p::revalidate);
        }

        private int run(Container p, int width, boolean place) {
            int in = Math.max(40, width - 2 * side);
            final int fit = Math.max(1, (in + DockFlow.this.gap) / (cell + DockFlow.this.gap));
            int gap = DockFlow.this.gap;
            int cols = fit, cw = (in - gap * (cols - 1)) / cols;
            boolean first = true;
            int y = 0, col = 0, rowH = 0;
            Component[] cs = p.getComponents();
            int from = 0;
            for (int i = 0; i < cs.length; i++) {
                Component c = cs[i];
                if (!c.isVisible()) continue;
                boolean full = has(c, FULL);
                if (!full && first && view != AUTO && c instanceof Card) { // вибір гравця
                    gap = view == LIST ? 6 : 12;
                    cols = view == LIST ? 1 : Math.max(1, Math.min(view, (in + gap) / (LEAST + gap)));
                    cw = (in - gap * (cols - 1)) / cols;
                } else if (!full && first) { // нова група: скільки в ній карток
                    gap = DockFlow.this.gap;
                    int n = 0, least = 0;
                    for (int k = i; k < cs.length && !has(cs[k], FULL); k++) if (cs[k].isVisible()) {
                        n++;
                        if (has(cs[k], ROOMY)) least = Math.max(least, (Integer) ((JComponent) cs[k]).getClientProperty(ROOMY));
                    }
                    cols = has(c, FEW) ? Math.min(fit, Math.max(2, n)) : fit;
                    if (least > 0) cols = Math.max(1, Math.min(cols, (in + gap) / (least + gap)));
                    cw = (in - gap * (cols - 1)) / cols;
                }
                first = full;
                if (full || col == cols) {
                    if (col > 0) y += rowH + gap;
                    col = 0;
                    rowH = 0;
                    from = i;
                }
                int h = height(c, full ? width : cw);
                if (full) {
                    if (place) c.setBounds(0, y, width, h);
                    y += h;
                    from = i + 1; // 21.12.2026: інакше вирівнювання сітки під ним міняло висоту і йому
                    continue;
                }
                if (h > rowH) {
                    rowH = h;
                    if (place) for (int k = from; k < i; k++) if (cs[k].isVisible()) cs[k].setSize(cs[k].getWidth(), rowH);
                }
                if (place) c.setBounds(side + col * (cw + gap), y, cw, rowH);
                col++;
            }
            if (col > 0) y += rowH + gap;
            return y;
        }

        private boolean has(Component c, String mark) {
            return c instanceof JComponent && ((JComponent) c).getClientProperty(mark) != null;
        }

        private int height(Component c, int w) {
            return c instanceof Tall ? ((Tall) c).heightFor(w) : c.getPreferredSize().height;
        }
    }
}
