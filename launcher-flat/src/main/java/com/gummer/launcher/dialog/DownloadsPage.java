/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.install.Downloads;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.util.Fonts;
import com.skcraft.launcher.Instance;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.util.List;
import java.util.Locale;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026 (гаммер: «повністю злизати меню завантаження в стім»): сторінка «Завантаження» поверх вмісту головного вікна, під
 * смугою спільноти. Зверху те, що йде зараз, зі швидкістю і графіком, нижче черга і встановлене.
 */
final class DownloadsPage extends JPanel {
    /** Під панеллю спільноти (PALETTE_LAYER), над вмістом вікна. */
    private static final Integer LAYER = 90;
    private static final int SIDE = 24, HEAD = 158, SPEEDS = 90;

    private static DownloadsPage open;
    /** Швидкість щосекунди, байти; рахується, поки щось завантажується, і коли сторінка закрита. */
    private static final long[] speeds = new long[SPEEDS];
    private static long last = -1, lastAt, most;
    private static final Timer meter = new Timer(1000, e -> measure());

    static {
        Downloads.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (Downloads.active() != null && !meter.isRunning()) {
                last = Downloads.total();
                lastAt = System.nanoTime();
                meter.start();
            }
            if (open != null) open.sync();
        }));
    }

    private final JFrame frame;
    private final Head head = new Head();
    private final JPanel rows = new JPanel();
    private final JScrollPane scroll;
    private final JCheckBox inGame = new JCheckBox(tr("downloads.inGame"));
    private final JButton back;
    private String shape = "";
    /** Ширина вмісту: решту сторінки закриває відкрита панель спільноти. */
    private int seen;
    private final ComponentAdapter fit = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            place();
        }

        @Override
        public void componentShown(ComponentEvent e) {
            place();
        }
    };

    private DownloadsPage(JFrame frame) {
        super(null);
        this.frame = frame;
        setOpaque(true);
        setBackground(LookTheme.palette().bg);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setOpaque(false);
        scroll = DockView.scroll(rows);
        inGame.setOpaque(false);
        inGame.setSelected(Downloads.inGame());
        inGame.addActionListener(e -> Downloads.setInGame(inGame.isSelected()));
        back = LookUi.secondary(new JButton(tr("downloads.back")));
        back.addActionListener(e -> close());
        add(head);
        add(scroll);
        add(inGame);
        add(back);
        addMouseListener(new MouseAdapter() { // клацання не проходять у вікно під сторінкою
        });
        addMouseWheelListener(e -> {
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "gc.close");
        getActionMap().put("gc.close", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                close();
            }
        });
        sync();
    }

    // ------------------------------------------------------------------ відкрити і закрити

    static void toggle() {
        if (open != null) close();
        else open();
    }

    static void open() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(DownloadsPage::open);
            return;
        }
        Window w = CommunityDock.mainWindow();
        if (!(w instanceof JFrame) || !w.isDisplayable()) return;
        if (open != null) {
            if (open.frame == w) return;
            close();
        }
        DownloadsPage p = new DownloadsPage((JFrame) w);
        open = p;
        p.frame.getLayeredPane().add(p, LAYER);
        p.frame.getLayeredPane().addComponentListener(p.fit);
        p.place();
        p.back.requestFocusInWindow();
    }

    static void close() {
        DownloadsPage p = open;
        if (p == null) return;
        open = null;
        JLayeredPane lp = p.frame.getLayeredPane();
        lp.removeComponentListener(p.fit);
        Rectangle r = p.getBounds();
        lp.remove(p);
        lp.repaint(r.x, r.y, r.width, r.height);
    }

    /** Панель спільноти відкрилась, закрилась чи стала іншої ширини. */
    static void fit() {
        if (open != null) open.place();
    }

    static boolean isOpen() {
        return open != null;
    }

    private void place() {
        JLayeredPane lp = frame.getLayeredPane();
        Container cp = frame.getContentPane();
        Point at = SwingUtilities.convertPoint(cp, 0, 0, lp);
        int w = cp.getWidth();
        for (Component c : cp.getComponents()) if (c instanceof CommunityDock && c.isVisible()) w = c.getX();
        /*
         * 29.12.2026 (гаммер: панель закривається, і «на мілісекунду стається це»: між сторінкою і панеллю видно вікно).
         * Сторінка була завширшки до місця, де панель стоятиме, а не де вона зараз. Тепер сторінка завжди на все вікно,
         * панель їде поверх неї, а звужується лише вміст: кнопки мають лишитись видимими біля відкритої панелі.
         */
        int cover = CommunityDock.restLeft(cp), see = cover == Integer.MAX_VALUE ? w : Math.min(w, Math.max(320, cover));
        Rectangle r = new Rectangle(at.x, at.y, w, cp.getHeight());
        if (r.equals(getBounds()) && see == seen) return;
        seen = see;
        if (!r.equals(getBounds())) setBounds(r);
        invalidate();
        validate();
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (seen >= getWidth()) return;
        LookTheme.Palette p = LookTheme.palette(); // шапка і її лінія йдуть далі під панель
        g.setColor(p.surface);
        g.fillRect(seen, 0, getWidth() - seen, HEAD - 1);
        g.setColor(p.line);
        g.fillRect(seen, HEAD - 1, getWidth() - seen, 1);
    }

    @Override
    public void doLayout() {
        int w = seen, h = getHeight();
        head.setBounds(0, 0, w, HEAD);
        Dimension b = back.getPreferredSize(), c = inGame.getPreferredSize();
        int foot = 52, y = h - foot;
        back.setBounds(w - SIDE - b.width, y + (foot - 34) / 2, b.width, 34);
        inGame.setBounds(SIDE - 4, y + (foot - c.height) / 2, Math.min(c.width, w - 3 * SIDE - b.width), c.height);
        scroll.setBounds(0, HEAD, w, Math.max(0, y - HEAD));
    }

    // ------------------------------------------------------------------ дані

    private static void measure() {
        long now = Downloads.total(), at = System.nanoTime();
        long speed = last < 0 ? 0 : Math.max(0, (long) ((now - last) * 1e9 / Math.max(1, at - lastAt)));
        last = now;
        lastAt = at;
        System.arraycopy(speeds, 1, speeds, 0, SPEEDS - 1);
        speeds[SPEEDS - 1] = speed;
        most = Math.max(most, speed);
        if (open != null) open.tick();
        if (!Downloads.any()) { // нічого не йде: графік лишається, лічильник спить
            speeds[SPEEDS - 1] = 0;
            meter.stop();
        }
    }

    private void tick() {
        head.refresh();
        for (Component c : rows.getComponents()) if (c instanceof Row) ((Row) c).refresh();
    }

    /** Перебудувати рядки, лише коли змінився сам список. */
    private void sync() {
        List<Downloads.Job> q = Downloads.queue(), d = Downloads.done();
        Downloads.Job now = q.isEmpty() ? null : q.get(0);
        StringBuilder s = new StringBuilder();
        for (Downloads.Job j : q) s.append(System.identityHashCode(j)).append(',');
        s.append('|');
        for (Downloads.Job j : d) s.append(System.identityHashCode(j)).append(',');
        head.show(now);
        if (!s.toString().equals(shape)) {
            shape = s.toString();
            rows.removeAll();
            rows.add(Box.createVerticalStrut(16));
            section(tr("downloads.next", Math.max(0, q.size() - 1)), null);
            if (q.size() < 2) empty(tr("downloads.nextEmpty"));
            for (int i = 1; i < q.size(); i++) row(q.get(i));
            rows.add(Box.createVerticalStrut(18));
            section(tr("downloads.doneList", d.size()), d.isEmpty() ? null : Downloads::clearDone);
            if (d.isEmpty()) empty(tr("downloads.doneEmpty"));
            for (Downloads.Job j : d) row(j);
            rows.add(Box.createVerticalStrut(12));
            rows.revalidate();
            rows.repaint();
        }
        tick();
    }

    private void section(String text, Runnable clear) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(0, SIDE, 8, SIDE));
        p.add(DockUi.plain(text, 15f, true, LookTheme.palette().text), BorderLayout.WEST);
        if (clear != null) {
            JButton b = LookUi.secondary(new JButton(tr("downloads.clear")));
            b.addActionListener(e -> clear.run());
            p.add(b, BorderLayout.EAST);
        }
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        rows.add(p);
    }

    private void empty(String text) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(2, SIDE, 6, SIDE));
        p.add(DockUi.plain(text, 13f, false, LookTheme.palette().text3), BorderLayout.WEST);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        rows.add(p);
    }

    private void row(Downloads.Job j) {
        rows.add(new Row(j));
        rows.add(Box.createVerticalStrut(6));
    }

    static String bytes(double b) {
        if (b < 1024 * 1024) return tr("downloads.kb", (long) (b / 1024));
        double mb = b / 1024 / 1024;
        return mb < 1024 ? tr("downloads.mb", String.format(Locale.ROOT, mb < 10 ? "%.1f" : "%.0f", mb).replace('.', ','))
                : tr("downloads.gb", String.format(Locale.ROOT, "%.1f", mb / 1024).replace('.', ','));
    }

    private static Icon icon(Downloads.Job j, int size) {
        Icon i = LaunchBar.iconOf(j.instance != null ? j.instance : Fetch.named(j.build()));
        return i == null ? new FunIcon(FunIcon.Kind.BOX, size) : LaunchBar.sized(i, size);
    }

    /** Рядок причини: перше речення помилки, повний текст у підказці. */
    private static String why(Downloads.Job j) {
        Throwable t = j.error();
        String m = t == null ? null : t.getLocalizedMessage();
        if (m == null || m.trim().isEmpty()) return tr("downloads.failed");
        m = LookUi.stripHtml(m).trim().replaceAll("\\s+", " ");
        return m.length() > 160 ? m.substring(0, 160) + "…" : m;
    }

    // ------------------------------------------------------------------ верх сторінки

    /** Що завантажується зараз: назва, поступ, пауза, швидкість і графік позаду. */
    private static final class Head extends JPanel {
        private final JButton pause = LookUi.primary(new JButton(" ")), drop = LookUi.secondary(new JButton(tr("downloads.cancel")));
        private Downloads.Job job;
        private Icon icon;
        private Downloads.State was;

        Head() {
            super(null);
            setOpaque(true);
            add(pause);
            add(drop);
            pause.addActionListener(e -> {
                if (job != null) Downloads.pause(job, job.state() != Downloads.State.PAUSED);
            });
            drop.addActionListener(e -> {
                if (job != null) Downloads.cancel(job);
            });
        }

        void show(Downloads.Job j) {
            if (j != job) {
                job = j;
                icon = j == null ? null : icon(j, 56);
            }
            boolean on = j != null;
            pause.setVisible(on);
            drop.setVisible(on);
            refresh();
        }

        void refresh() {
            Downloads.State s = job == null ? null : job.state();
            if (s != was) {
                was = s;
                pause.setText(tr(s == Downloads.State.PAUSED ? "downloads.resume" : "downloads.pause"));
                revalidate();
            }
            repaint();
        }

        @Override
        public void doLayout() {
            int w = getWidth(), pw = pause.getPreferredSize().width, dw = drop.getPreferredSize().width;
            drop.setBounds(w - SIDE - dw, HEAD - 50, dw, 32);
            pause.setBounds(w - SIDE - dw - 8 - pw, HEAD - 50, pw, 32);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            g.setColor(p.surface);
            g.fillRect(0, 0, w, h);
            graph(g, p, w, h);
            g.setColor(p.line);
            g.fillRect(0, h - 1, w, 1);
            Font base = UIManager.getFont("Label.font");
            Font title = Fonts.derive(base, Font.BOLD, 20f), text = base.deriveFont(13f), small = base.deriveFont(11.5f);
            if (job == null) {
                g.setFont(title);
                g.setColor(p.text);
                g.drawString(tr("downloads.title"), SIDE, 52);
                g.setFont(text);
                g.setColor(p.text2);
                g.drawString(tr("downloads.idle"), SIDE, 78);
                g.dispose();
                return;
            }
            // справа швидкість, як у Steam: зараз і найбільша
            long now = was == Downloads.State.RUNNING ? speeds[SPEEDS - 1] : 0;
            String a = tr("downloads.net"), b = tr("downloads.most");
            String av = tr("downloads.perSecond", bytes(now)), bv = tr("downloads.perSecond", bytes(most));
            FontMetrics sm = g.getFontMetrics(small), tm = g.getFontMetrics(Fonts.derive(base, Font.BOLD, 14f));
            int bw = Math.max(sm.stringWidth(b), tm.stringWidth(bv)), aw = Math.max(sm.stringWidth(a), tm.stringWidth(av));
            int bx = w - SIDE - bw, ax = bx - 28 - Math.max(aw, 84);
            stat(g, p, a, av, ax, small, tm.getFont());
            stat(g, p, b, bv, bx, small, tm.getFont());

            icon.paintIcon(this, g, SIDE, 26);
            int x = SIDE + 56 + 16;
            g.setFont(title);
            g.setColor(p.text);
            g.drawString(BottomBar.clip(job.title, g.getFontMetrics(title), Math.max(60, ax - 24 - x)), x, 48);
            g.setFont(text);
            g.setColor(p.text2);
            String s = Downloads.line(job);
            g.drawString(BottomBar.clip(s, g.getFontMetrics(text), Math.max(60, ax - 24 - x)), x, 72);
            double d = job.started() ? job.progress() : -1;
            int by = h - 36, right = pause.isVisible() ? pause.getX() - 20 : w - SIDE, len = Math.max(60, right - SIDE);
            String pc = d >= 0 ? (int) Math.floor(d * 100) + "%" : "";
            int pcw = g.getFontMetrics(text).stringWidth("100%") + 12;
            bar(g, p, SIDE, by, len - pcw, 8, d, was == Downloads.State.RUNNING);
            g.setColor(p.text);
            g.drawString(pc, SIDE + len - pcw + 12, by + 9);
            g.dispose();
        }

        private static void stat(Graphics2D g, LookTheme.Palette p, String name, String value, int x, Font small, Font bold) {
            g.setFont(small);
            g.setColor(p.text3);
            g.drawString(name, x, 42);
            g.setFont(bold);
            g.setColor(p.text);
            g.drawString(value, x, 62);
        }

        /** Стовпчики швидкості на всю ширину, найновіший праворуч. */
        private void graph(Graphics2D g, LookTheme.Palette p, int w, int h) {
            long top = 1;
            for (long s : speeds) top = Math.max(top, s);
            if (top < 2048) return;
            double step = w / (double) SPEEDS;
            g.setColor(DockUi.alpha(p.accent, 46));
            for (int i = 0; i < SPEEDS; i++) {
                int bh = (int) Math.round((h - 40) * (speeds[i] / (double) top));
                if (bh < 1) continue;
                int x = (int) Math.round(i * step), next = (int) Math.round((i + 1) * step);
                g.fillRect(x, h - bh, Math.max(1, next - x - 2), bh);
            }
        }
    }

    private static void bar(Graphics2D g, LookTheme.Palette p, int x, int y, int w, int h, double d, boolean run) {
        g.setColor(p.surface3);
        g.fillRoundRect(x, y, w, h, h, h);
        if (d <= 0) return;
        g.setColor(run ? p.accent : p.text3);
        g.fillRoundRect(x, y, Math.max(h, (int) Math.round(w * Math.min(1, d))), h, h, h);
    }

    // ------------------------------------------------------------------ рядок

    private static final class Row extends JPanel {
        private static final int H = 62;
        private final Downloads.Job job;
        private final Icon icon;
        private final JButton go = new JButton(), away;
        private String line = "", tip;
        private double part = -2;
        private Downloads.State was;

        Row(Downloads.Job j) {
            super(null);
            job = j;
            icon = icon(j, 38);
            setOpaque(false);
            boolean over = j.state() == Downloads.State.DONE || j.state() == Downloads.State.FAILED;
            away = new DockUi.Round(DockUi.cross(12), 30, null, tr(over ? "downloads.forget" : "downloads.cancel"), null, () -> {
                if (over) Downloads.clear(j);
                else Downloads.cancel(j);
            });
            go.addActionListener(e -> act());
            add(go);
            add(away);
            refresh();
        }

        private void act() {
            switch (job.state()) {
                case DONE:
                    Fetch.play(job.instance != null ? job.instance : Fetch.named(job.build()));
                    break;
                case FAILED:
                    if (job.retry() != null) {
                        Downloads.clear(job);
                        job.retry().run();
                    }
                    break;
                default:
                    Downloads.first(job);
            }
        }

        void refresh() {
            Downloads.State s = job.state();
            String l = s == Downloads.State.FAILED ? why(job) : Downloads.line(job);
            double d = job.started() && s != Downloads.State.DONE && s != Downloads.State.FAILED ? job.progress() : -1;
            if (s == was && l.equals(line) && Math.abs(d - part) < 0.002) return;
            if (s != was) {
                boolean done = s == Downloads.State.DONE, failed = s == Downloads.State.FAILED;
                go.setText(tr(done ? "downloads.play" : failed ? "downloads.again" : "downloads.now"));
                if (done) LookUi.primary(go);
                else LookUi.secondary(go);
                go.setVisible(done ? job.build() != null : !failed || job.retry() != null);
                revalidate();
            }
            was = s;
            line = l;
            part = d;
            if (!l.equals(tip)) setToolTipText(tip = s == Downloads.State.FAILED ? l : null);
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(300, H);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, H);
        }

        @Override
        public void doLayout() {
            int right = getWidth() - SIDE - 12, gw = go.getPreferredSize().width;
            away.setBounds(right - 30, (H - 30) / 2, 30, 30);
            go.setBounds(right - 30 - 8 - gw, (H - 32) / 2, gw, 32);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            g.setColor(p.surface);
            g.fillRoundRect(SIDE, 0, getWidth() - 2 * SIDE, H, p.radius * 2, p.radius * 2);
            icon.paintIcon(this, g, SIDE + 12, (H - 38) / 2);
            Font base = UIManager.getFont("Label.font"), bold = Fonts.derive(base, Font.BOLD, 14f), text = base.deriveFont(12.5f);
            int x = SIDE + 62, room = (go.isVisible() ? go.getX() : away.getX()) - 16 - x;
            boolean bar = part >= 0;
            g.setFont(bold);
            g.setColor(p.text);
            g.drawString(BottomBar.clip(job.title, g.getFontMetrics(bold), room), x, bar ? 22 : 26);
            g.setFont(text);
            g.setColor(was == Downloads.State.FAILED ? p.danger : p.text2);
            g.drawString(BottomBar.clip(line, g.getFontMetrics(text), room), x, bar ? 39 : 45);
            if (bar) bar(g, p, x, 47, Math.min(room, 420), 5, part, false);
            g.dispose();
        }
    }
}
