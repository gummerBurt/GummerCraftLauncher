/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.install.Downloads;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.MorphRootPane;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026 (гаммер: «помістити його де всі звикли - знизу ... класно мати таку нижню панель як в стімі - додати гру,
 * друзі й чат, завантаження»): смуга на всю ширину головного вікна, однакова в трьох виглядах. Живе в кореневій панелі під
 * вмістом ({@link MorphRootPane#setBar}), тож саме вікно, панель спільноти і фон рахуються так, ніби смуги немає.
 */
final class BottomBar extends JPanel {
    static final int H = MorphRootPane.BAR;
    private static final int SIDE = 10;

    private final JFrame frame;
    private final Cell add = new Cell(new FunIcon(FunIcon.Kind.ROCKET, 16), tr("bar.add"));
    private final Cell find = new Cell(new com.formdev.flatlaf.icons.FlatSearchIcon(), tr("bar.find"));
    private final Cell friends = new Cell(new FunIcon(FunIcon.Kind.CHAT, 16), tr("bar.friends"));
    private final Middle middle = new Middle();
    private final Timer tick = new Timer(500, e -> middle.refresh());
    private final Runnable changed = () -> SwingUtilities.invokeLater(this::changed);

    private BottomBar(JFrame frame) {
        super(null);
        this.frame = frame;
        setOpaque(true);
        add(add);
        add(find);
        add(middle);
        add(friends);
        find.setVisible(false);
        add.addActionListener(e -> {
            DownloadsPage.close();
            BuildWizard.open();
        });
        find.addActionListener(e -> QuickFind.toggle(frame));
        friends.addActionListener(e -> CommunityDock.togglePeople());
        resizeZone();
        changed();
    }

    /** До {@code pack()}: вікно одразу вище на смугу. */
    static void install(JFrame frame) {
        if (!(frame.getRootPane() instanceof MorphRootPane)) return;
        ((MorphRootPane) frame.getRootPane()).setBar(new BottomBar(frame), H);
    }

    /** Пошук не став у заголовок вікна (Mac, Linux з рамкою системи): його місце тут. */
    static void showFind(JFrame frame, boolean on) {
        JComponent b = frame.getRootPane() instanceof MorphRootPane ? ((MorphRootPane) frame.getRootPane()).bar() : null;
        if (b instanceof BottomBar && ((BottomBar) b).find.isVisible() != on) {
            ((BottomBar) b).find.setVisible(on);
            b.revalidate();
            b.repaint();
        }
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Downloads.addListener(changed);
        changed();
    }

    @Override
    public void removeNotify() {
        Downloads.removeListener(changed);
        tick.stop();
        super.removeNotify();
    }

    private void changed() {
        boolean run = Downloads.active() != null && isDisplayable();
        if (run && !tick.isRunning()) tick.start();
        else if (!run && tick.isRunning()) tick.stop();
        middle.refresh();
    }

    @Override
    public void doLayout() {
        int w = getWidth(), h = getHeight(), x = SIDE;
        for (Cell c : new Cell[]{add, find}) {
            if (!c.isVisible()) continue;
            int cw = c.getPreferredSize().width;
            c.setBounds(x, 0, cw, h);
            x += cw + 4;
        }
        int fw = friends.getPreferredSize().width, right = w - SIDE - fw;
        friends.setBounds(right, 0, fw, h);
        int room = 2 * Math.min(w / 2 - x - 8, right - 8 - w / 2), mw = Math.max(Math.min(120, middle.getPreferredSize().width), Math.min(room, middle.getPreferredSize().width));
        middle.setBounds((w - mw) / 2, 0, mw, h);
    }

    @Override
    protected void paintComponent(Graphics g) {
        LookTheme.Palette p = LookTheme.palette();
        g.setColor(p.bg);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(p.line);
        g.fillRect(0, 0, getWidth(), 1);
    }

    /*
     * Рамка FlatLaf (Linux) тягне вікно за край шару вікна, а він тепер закінчується над смугою: нижній край тягне сама смуга.
     */
    private void resizeZone() {
        MouseAdapter m = new MouseAdapter() {
            private int from = -1, high;

            private boolean edge(MouseEvent e) {
                return frame.isUndecorated() && frame.getRootPane().getWindowDecorationStyle() != JRootPane.NONE
                        && (frame.getExtendedState() & Frame.MAXIMIZED_VERT) == 0 && e.getY() >= getHeight() - 5;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setCursor(edge(e) ? Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR) : null);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                from = edge(e) ? e.getYOnScreen() : -1;
                high = frame.getHeight();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (from >= 0) frame.setSize(frame.getWidth(), Math.max(frame.getMinimumSize().height, high + e.getYOnScreen() - from));
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }

    /** Завантаження посередині: напис і поступ, клік відкриває сторінку. */
    private static final class Middle extends JButton {
        private String text = "", side = "";
        private double part = -1;
        private Downloads.State state;

        Middle() {
            setContentAreaFilled(false);
            setBorder(null);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(DockUi.plain("", 12.5f, false, Color.WHITE).getFont());
            addActionListener((ActionListener) e -> DownloadsPage.toggle());
        }

        void refresh() {
            java.util.List<Downloads.Job> q = Downloads.queue();
            Downloads.Job j = q.isEmpty() ? null : q.get(0);
            String t, s = "";
            double d = -1;
            Downloads.State st = null;
            if (j == null) {
                java.util.List<Downloads.Job> over = Downloads.done();
                int n = 0;
                for (Downloads.Job x : over) if (x.state() == Downloads.State.DONE) n++;
                boolean failed = !over.isEmpty() && over.get(0).state() == Downloads.State.FAILED;
                t = failed ? tr("bar.failed", over.get(0).title) : n > 0 ? tr("bar.done", n) : tr("bar.idle");
            } else {
                st = j.state();
                d = j.started() ? j.progress() : -1;
                t = q.size() > 1 ? tr("bar.more", j.title, q.size() - 1) : j.title;
                s = st == Downloads.State.RUNNING ? d >= 0 ? (int) Math.floor(d * 100) + "%" : "" : Downloads.line(j);
            }
            if (t.equals(text) && s.equals(side) && Math.abs(d - part) < 0.002 && st == state) return;
            int was = getPreferredSize().width;
            text = t;
            side = s;
            part = d;
            state = st;
            getAccessibleContext().setAccessibleName(tr("downloads.title") + ": " + t + " " + s);
            if (getPreferredSize().width != was) revalidate();
            repaint();
        }

        /** 29.12.2026 (гаммер: «набагато ширша, ніж мала б бути»): без завантажень рівно стільки, скільки займає напис. */
        @Override
        public FontMetrics getFontMetrics(Font f) { // ширина напису, як на екрані з його масштабом
            return com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(state != null ? 560 : 8 + 16 + 8 + getFontMetrics(getFont()).stringWidth(text) + 10, H);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            boolean hot = getModel().isRollover() || isFocusOwner(), busy = state != null;
            FontMetrics m = g.getFontMetrics(getFont());
            int w = getWidth(), h = getHeight(), icon = 16, gap = 8;
            g.setFont(getFont());
            int sw = side.isEmpty() ? 0 : m.stringWidth(side) + 12;
            String t = clip(text, m, w - icon - gap - sw - 16);
            if (hot && !busy) { // як у сусідніх кнопок смуги
                g.setColor(p.surface2);
                g.fillRoundRect(0, 4, w, h - 7, 10, 10);
            }
            int x = 8, y = (h - m.getHeight()) / 2 + m.getAscent() - (busy ? 3 : 0);
            new FunIcon(FunIcon.Kind.DOWNLOAD, icon).paintIcon(this, g, x, (h - icon) / 2 - (busy ? 3 : 0));
            g.setColor(hot ? p.text : busy ? p.text : p.text2);
            g.drawString(t, x + icon + gap, y);
            if (sw > 0) {
                g.setColor(p.text2);
                g.drawString(side, w - 8 - m.stringWidth(side), y);
            }
            if (busy) {
                int by = h - 8, bw = w - 16;
                g.setColor(p.surface3);
                g.fillRoundRect(8, by, bw, 4, 4, 4);
                if (part > 0) {
                    g.setColor(state == Downloads.State.RUNNING ? p.accent : p.text3);
                    g.fillRoundRect(8, by, Math.max(4, (int) Math.round(bw * Math.min(1, part))), 4, 4, 4);
                }
            }
            g.dispose();
        }
    }

    static String clip(String s, FontMetrics m, int w) {
        if (m.stringWidth(s) <= w) return s;
        int n = s.length();
        while (n > 0 && m.stringWidth(s.substring(0, n) + "…") > w) n--;
        return s.substring(0, n) + "…";
    }

    /** Кнопка смуги: значок і напис. */
    private static final class Cell extends JButton {
        private final Icon icon;

        Cell(Icon icon, String text) {
            super(text);
            this.icon = icon;
            setContentAreaFilled(false);
            setBorder(null);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(DockUi.plain("", 12.5f, false, Color.WHITE).getFont());
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(16 + 7 + getFontMetrics(getFont()).stringWidth(getText()) + 16, H);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            boolean hot = getModel().isRollover() || isFocusOwner();
            if (hot) {
                g.setColor(p.surface2);
                g.fillRoundRect(0, 4, getWidth(), getHeight() - 7, 10, 10);
            }
            icon.paintIcon(this, g, 8, (getHeight() - 16) / 2);
            FontMetrics m = g.getFontMetrics(getFont());
            g.setFont(getFont());
            g.setColor(hot ? p.text : p.text2);
            g.drawString(getText(), 31, (getHeight() - m.getHeight()) / 2 + m.getAscent());
            g.dispose();
        }
    }
}
