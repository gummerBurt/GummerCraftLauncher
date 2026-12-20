/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026 (гаммер: «пкм як і весь інтерфейс чату та спільноти..недопрацьовані. Вони не в стилі лаунчера (я про стиль
 * "аккаунт на гк", лайк тут взагалі приліпився вліво»): шматки «Спільноти» ({@link CommunityDock}, {@link PlayerCard},
 * {@link ProfileBadges}) у стилі вікна «Акаунт на ГаммерКрафті» ({@link AccountUi}): круглі кнопки з лічильником, меню
 * з іконками, бульбашки, рядки, що підсвічуються, і невеликі вікна з іконкою в заголовку.
 */
final class DockUi {

    private DockUi() {
    }

    static Graphics2D smooth(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    // ------------------------------------------------------------------ круглі кнопки

    /** Кругла кнопка з іконкою; {@code count}: червоний лічильник у кутку (0: немає), {@code fill} null: сіра. */
    static final class Round extends JButton {
        private final int size;
        private final Color fill;
        private final IntSupplier count;

        Round(Icon icon, int size, Color fill, String tip, IntSupplier count, Runnable action) {
            super(icon);
            this.size = size;
            this.fill = fill;
            this.count = count;
            setToolTipText(tip);
            getAccessibleContext().setAccessibleName(tip);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            setMargin(new Insets(0, 0, 0, 0));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> action.run());
        }

        /** Місце під лічильник праворуч від кола. */
        private int room() {
            return count == null ? 0 : 5;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(size + room(), size);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            ButtonModel m = getModel();
            int y = (getHeight() - size) / 2;
            Color bg = fill == null ? (m.isRollover() || m.isPressed() ? p.surface3 : p.surface2) : !isEnabled() ? p.surface3
                    : m.isPressed() ? p.accentPressed : m.isRollover() ? p.accentHover : fill;
            g.setColor(bg);
            g.fillOval(0, y, size, size);
            Icon i = getIcon();
            if (i != null) i.paintIcon(this, g, (size - i.getIconWidth()) / 2, y + (size - i.getIconHeight()) / 2);
            int n = count == null ? 0 : count.getAsInt();
            if (n > 0) badge(g, n, getWidth(), 0, getFont());
            g.dispose();
        }
    }

    /** Червоний лічильник, правий верхній кут у точці (right, top). */
    static void badge(Graphics2D g, int n, int right, int top, Font base) {
        String s = n > 99 ? "99+" : String.valueOf(n);
        Font f = base.deriveFont(Font.BOLD, 10.5f);
        int h = 16, w = Math.max(h, g.getFontMetrics(f).stringWidth(s) + 8);
        g.setColor(AccountUi.BADGE);
        g.fillRoundRect(right - w, top, w, h, h, h);
        g.setColor(Color.WHITE);
        FunIcon.centerText(g, f, s, right - w / 2.0, top + h / 2.0);
    }

    // ------------------------------------------------------------------ меню

    /** Меню правої кнопки: пункти з іконками і заокругленим виділенням. */
    static JPopupMenu menu() {
        return new JPopupMenu();
    }

    static JMenuItem item(JPopupMenu menu, Icon icon, String text, Runnable action) {
        JMenuItem i = styled(new JMenuItem(text, icon));
        if (action == null) i.setEnabled(false);
        else i.addActionListener(e -> action.run());
        menu.add(i);
        return i;
    }

    /** Пункт у підменю (розділ «Модератор»). */
    static JMenuItem item(JMenu menu, FunIcon.Kind icon, String text, Runnable action) {
        JMenuItem i = styled(new JMenuItem(text, new FunIcon(icon, 18)));
        i.addActionListener(e -> action.run());
        menu.add(i);
        return i;
    }

    /*
     * 19.12.2026 (гаммер: «для модерів додай категорію "Модератор" для кнопок модерації, щоб випадково не
     * поприховували чиїсь повідомлення»): дії модератора в окремому підменю, до них ще один рух миші.
     */
    static JMenu submenu(JPopupMenu menu, FunIcon.Kind icon, String text) {
        JMenu m = styled(new JMenu(text));
        m.setIcon(new FunIcon(icon, 18));
        menu.add(m);
        return m;
    }

    /** Нік у написі меню: довгий (Discord з ролями) скорочено, щоб меню не ставало на пів екрана. */
    static String shortNick(String nick) {
        if (nick == null) return "";
        return nick.length() <= 22 ? nick : nick.substring(0, 21).trim() + "…";
    }

    /**
     * Показати меню біля точки, але цілком у вікні: на краю вікна його праву частину раніше обрізало (тест гаммера 19.12:
     * «Згадати @[Own», «Копіювати текс»).
     */
    static void showInside(JPopupMenu menu, Component c, int x, int y) {
        Window w = SwingUtilities.getWindowAncestor(c);
        Dimension d = menu.getPreferredSize();
        if (w != null && w.isShowing() && c.isShowing()) {
            Point at = new Point(x, y);
            SwingUtilities.convertPointToScreen(at, c);
            Rectangle wr = w.getBounds();
            Insets in = w.getInsets();
            int right = wr.x + wr.width - in.right - 4, bottom = wr.y + wr.height - in.bottom - 4;
            if (at.x + d.width > right) at.x = Math.max(wr.x + in.left + 4, right - d.width);
            if (at.y + d.height > bottom) at.y = Math.max(wr.y + in.top + 4, bottom - d.height);
            SwingUtilities.convertPointFromScreen(at, c);
            x = at.x;
            y = at.y;
        }
        menu.show(c, x, y);
    }

    private static <T extends JMenuItem> T styled(T i) {
        LookTheme.Palette p = LookTheme.palette();
        i.setFont(i.getFont().deriveFont(13f));
        i.setIconTextGap(10);
        i.setMargin(new Insets(6, 8, 6, 14));
        i.putClientProperty("FlatLaf.style", "selectionArc: 10; selectionInsets: 1,5,1,5; minimumIconSize: 20,20; selectionBackground: "
                + LookUi.hex(p.surface3) + "; selectionForeground: " + LookUi.hex(p.text));
        return i;
    }

    static JMenuItem item(JPopupMenu menu, FunIcon.Kind icon, String text, Runnable action) {
        return item(menu, new FunIcon(icon, 18), text, action);
    }

    static void separator(JPopupMenu menu) {
        menu.addSeparator();
    }

    /** Реакції рівним рядком на всю ширину меню; моя підсвічена. {@code pick}: натиснутий ключ. */
    static JComponent reactionRow(final Community.Message m, final JPopupMenu menu, final Consumer<String> pick) {
        // 19.12.2026: кнопки свого розміру по центру; GridLayout розтягував їх на всю ширину меню (широке меню через довгий нік)
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(4, 8, 4, 8));
        for (final String k : Community.REACTIONS) {
            Community.Reaction have = m.reactions.get(k);
            final boolean mine = have != null && have.mine();
            JButton b = new JButton(Emoji.icon(CommunityDock.rxEmoji(k), 22)) {
                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = smooth(g0);
                    LookTheme.Palette p = LookTheme.palette();
                    com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 14,
                            mine ? alpha(p.accentText, 60) : getModel().isRollover() ? p.surface3 : p.surface2, mine ? p.accentText : null);
                    Icon i = getIcon();
                    i.paintIcon(this, g, (getWidth() - i.getIconWidth()) / 2, (getHeight() - i.getIconHeight()) / 2);
                    g.dispose();
                }
            };
            b.setContentAreaFilled(false);
            b.setBorderPainted(false);
            b.setFocusable(false);
            b.setOpaque(false);
            b.setPreferredSize(new Dimension(46, 36));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            b.setToolTipText(tr(mine ? "community.rx.remove" : "community.rx.add"));
            b.addActionListener(e -> {
                menu.setVisible(false);
                pick.accept(k);
            });
            row.add(b);
        }
        return row;
    }

    // ------------------------------------------------------------------ рядки і бульбашки

    /** Рядок списку: заокруглена підсвітка під мишею на всю ширину, клік будь-де (крім кнопок) виконує дію. */
    static final class Row extends JPanel {
        private boolean hover;

        Row(LayoutManager l, final Runnable action) {
            super(l);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    set(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    set(contains(e.getPoint()) && SwingUtilities.getDeepestComponentAt(Row.this, e.getX(), e.getY()) != Row.this);
                }

                private void set(boolean on) {
                    if (hover == on) return;
                    hover = on;
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) action.run();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (!hover) return;
            Graphics2D g = smooth(g0);
            g.setColor(alpha(Color.WHITE, 18));
            g.fillRoundRect(6, 1, getWidth() - 12, getHeight() - 2, 16, 16);
            g.dispose();
        }
    }

    /** Заокруглене тло; {@code bar}: смужка зліва (цитата, закріплене) або null. */
    static class Box extends JPanel {
        private final Color bg, bar;
        private final int arc;

        Box(LayoutManager l, Color bg, int arc, Color bar) {
            super(l);
            this.bg = bg;
            this.arc = arc;
            this.bar = bar;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            g.setColor(bg);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            if (bar != null) {
                g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), arc, arc));
                g.setColor(bar);
                g.fillRect(0, 0, 3, getHeight());
            }
            g.dispose();
        }
    }

    /** Два рядки «хто / що» з трьома крапками в кінці: цитата в бульбашці і смужка «Відповідь для ...». */
    static JPanel twoLines(String who, String what, Color whoColor, Color whatColor) {
        JPanel t = new JPanel(new GridLayout(2, 1, 0, 0));
        t.setOpaque(false);
        JLabel a = plain(who, 11.5f, true, whoColor), b = plain(what, 11.5f, false, whatColor);
        a.setMinimumSize(new Dimension(0, a.getPreferredSize().height));
        b.setMinimumSize(new Dimension(0, b.getPreferredSize().height));
        t.add(a);
        t.add(b);
        return t;
    }

    static JLabel plain(String s, float size, boolean bold, Color fg) {
        JLabel l = new JLabel();
        l.putClientProperty("html.disable", Boolean.TRUE); // нік і текст гравця: ніколи не розмітка
        l.setText(s);
        l.setFont(l.getFont().deriveFont(bold ? Font.BOLD : Font.PLAIN, size));
        l.setForeground(fg);
        return l;
    }

    /** Текст повідомлення під перенос на ширину до {@code max}: ширина за найдовшим рядком, висота одразу правильна. */
    static JComponent text(String s, Font f, Color fg, int max) {
        JComponent c = BuildShare.body(s, f, fg);
        FontMetrics fm = c.getFontMetrics(f);
        int w = 0;
        boolean emoji = Emoji.has(s);
        for (String line : s.split("\n", -1)) w = Math.max(w, fm.stringWidth(line) + (emoji ? fm.getHeight() : 3));
        w = Math.max(14, Math.min(max, w));
        Dimension d = fixed(c, w).getPreferredSize();
        c.setMinimumSize(d); // у поля свій найменший розмір (~60 px), і бульбашка «ок» була втричі ширша за текст
        return c;
    }

    /** Порожній список: велика іконка і текст по центру (вужчий за {@link AccountUi#empty}). */
    static JPanel empty(FunIcon.Kind icon, String text) {
        JPanel p = new JPanel(new MigLayout("insets 40 16 20 16, wrap 1, fillx, gap 0 10", "[grow,center]", ""));
        p.setOpaque(false);
        p.add(FunIcon.label(icon, 56));
        JTextArea a = KidUi.text(text, 13.5f, true);
        int w = Math.min(230, a.getFontMetrics(a.getFont()).stringWidth(text) + 6);
        a.setSize(w, Short.MAX_VALUE);
        p.add(a, "w " + w + "!, wmin 0");
        return p;
    }

    /** 18.12.2026 (гаммер: «поки список онлайн завантажується, додай "три крапочки"»): три крапки хвилею, поки чекаємо. */
    static final class Dots extends JPanel {
        private final Timer timer = new Timer(40, e -> repaint());

        Dots(String what) {
            setOpaque(false);
            getAccessibleContext().setAccessibleName(what);
            setAlignmentX(LEFT_ALIGNMENT);
            setPreferredSize(new Dimension(60, 96));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));
        }

        {
            // 18.12.2026 (заміри простою): крапки списку онлайн стоять у прихованій панелі «Спільнота» від самого запуску,
            // і таймер 25 разів на секунду будив EDT, хоча малювати не було що. Тепер крутиться, лише поки крапки видно
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0) return;
                if (isShowing() && !LookTheme.LITE) timer.start();
                else timer.stop();
            });
        }

        @Override
        public void addNotify() {
            super.addNotify();
            if (isShowing() && !LookTheme.LITE) timer.start();
        }

        @Override
        public void removeNotify() {
            timer.stop();
            super.removeNotify();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            double t = LookTheme.LITE ? 0 : System.currentTimeMillis() % 1200 / 1200.0;
            for (int i = 0; i < 3; i++) {
                double k = LookTheme.LITE ? 0.5 : Math.max(0, Math.sin((t - i * 0.14) * 2 * Math.PI)); // 0..1, кожна трохи пізніше
                g.setColor(alpha(LookTheme.palette().text2, 90 + (int) (165 * k)));
                double d = 9, x = getWidth() / 2.0 + (i - 1) * 18 - d / 2, y = getHeight() / 2.0 - d / 2 - 6 * k;
                g.fill(new java.awt.geom.Ellipse2D.Double(x, y, d, d));
            }
            g.dispose();
        }
    }

    /** Підзаголовок групи в списку онлайн. */
    static JComponent section(String text, int count) {
        JPanel s = AccountUi.section(text, count);
        s.setBorder(new EmptyBorder(8, 14, 2, 14));
        s.setMaximumSize(new Dimension(Integer.MAX_VALUE, s.getPreferredSize().height));
        return s;
    }

    // ------------------------------------------------------------------ невеликі вікна

    /** Вікно в стилі лаунчера: Esc закриває, скло під ним ставить {@link #show}. */
    static JDialog dialog(Window owner, String title, boolean modal) {
        final JDialog d = new JDialog(owner, title, modal ? Dialog.ModalityType.DOCUMENT_MODAL : Dialog.ModalityType.MODELESS);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        return d;
    }

    /** Колонка вмісту шириною {@code w}. */
    static JPanel column(int w) {
        return new JPanel(new MigLayout("insets 18 20 16 20, wrap 1, gap 0 10", "[" + w + "!,fill]", ""));
    }

    /** Заголовок вікна: іконка, назва, підпис (null: без). */
    static JPanel head(FunIcon.Kind icon, String title, String sub, int w) {
        JPanel h = new JPanel(new MigLayout("insets 0, gap 12 2, fillx", "[][0:0:,grow,fill]", "[]0[]"));
        h.setOpaque(false);
        h.add(FunIcon.label(icon, 42), sub == null ? "" : "spany 2, aligny top");
        h.add(LookUi.title(title, 18f), "wrap, wmin 0");
        if (sub != null) h.add(fixed(KidUi.text(sub, 13f, true), w - 54), "wmin 0");
        return h;
    }

    /** Текст з переносом рівно на ширину {@code w}: висота одразу правильна, вікно не перекладається. */
    static <T extends JComponent> T fixed(T c, int w) {
        c.setSize(w, Short.MAX_VALUE);
        c.setPreferredSize(new Dimension(w, c.getPreferredSize().height));
        return c;
    }

    /** Кнопки праворуч знизу. */
    static JPanel buttons(JButton... bs) {
        JPanel p = new JPanel(new MigLayout("insets 4 0 0 0, gap 8 0, alignx right", "", ""));
        p.setOpaque(false);
        for (JButton b : bs) p.add(b, "h 34!");
        return p;
    }

    static void show(JDialog d, JPanel content, Window owner) {
        d.setContentPane(content);
        LookUi.decorate(d, owner);
        d.pack();
        d.setResizable(false);
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }
}
