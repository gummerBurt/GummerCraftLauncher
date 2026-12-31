/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;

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

    /** Прокрутити сторінку до кінця, коли розкладка вже врахувала нові рядки. */
    static void toEnd(final JComponent body) {
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
            JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, body);
            if (sp == null) return;
            // 28.12.2026: доки картинки їдуть, замість рядків крапки, і кінець списку ще вгорі
            if (body instanceof DockFlow && ((DockFlow) body).gated()) {
                ((DockFlow) body).whenOpen(() -> toEnd(body));
                return;
            }
            sp.validate();
            sp.getVerticalScrollBar().setValue(sp.getVerticalScrollBar().getMaximum());
        }));
    }

    private DockUi() {
    }

    static Graphics2D smooth(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    private static final Graphics2D RULER = smooth(new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB).createGraphics());

    /**
     * Ширина тексту так, як його намалює {@link #smooth}. 22.12.2026: метрики самого компонента рахують інше згладжування, і
     * рядок виходив на кілька пікселів ширшим за розрахований.
     */
    static FontMetrics metrics(Font f) {
        return RULER.getFontMetrics(f);
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    /** Колір з прозорістю для FlatLaf.style: #RRGGBBAA. */
    static String hexA(Color c, int a) {
        return String.format("#%02X%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    // ------------------------------------------------------------------ круглі кнопки

    /** Три крапки в рядок: «ще дії». */
    static final class Dots3 implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = smooth(g0);
            g.setColor(LookTheme.palette().text);
            for (int i = 0; i < 3; i++) g.fillOval(x + i * 6, y, 4, 4);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 4;
        }
    }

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

    /** 22.12.2026 (гаммер: «Аватарка собі самотньо стоїть»): своя аватарка в заголовку, а де є місце, то і з ніком. */
    static final class Me extends JButton {
        private static final int H = 32;
        private boolean named;

        Me(String tip, final Runnable action) {
            setToolTipText(tip);
            getAccessibleContext().setAccessibleName(tip);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            putClientProperty("html.disable", Boolean.TRUE);
            setFont(Fonts.derive(getFont(), Font.BOLD, 13f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> action.run());
        }

        void who(Icon face, String nick) {
            setIcon(face);
            setText(nick);
            revalidate();
            repaint();
        }

        int wide(boolean withNick) {
            String t = getText();
            return withNick && t != null && !t.isEmpty() ? H + 8 + getFontMetrics(getFont()).stringWidth(t) + 14 : H;
        }

        /** Скільки місця дали, так і виглядає: повна ширина з ніком чи сама голова. */
        void named(boolean on) {
            named = on;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(wide(named), H);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = Math.min(getWidth(), wide(named)), y = (getHeight() - H) / 2;
            g.setColor(getModel().isRollover() || getModel().isPressed() ? p.surface3 : p.surface2);
            g.fillRoundRect(0, y, w, H, H, H);
            Icon i = getIcon();
            if (i != null) i.paintIcon(this, g, (H - i.getIconWidth()) / 2, y + (H - i.getIconHeight()) / 2);
            if (named && getText() != null) {
                g.setFont(getFont());
                g.setColor(p.text);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(getText(), H + 8, y + (H - fm.getHeight()) / 2 + fm.getAscent());
            }
            g.dispose();
        }
    }

    /** Червоний лічильник, правий верхній кут у точці (right, top). */
    static void badge(Graphics2D g, int n, int right, int top, Font base) {
        String s = n > 99 ? "99+" : String.valueOf(n);
        Font f = Fonts.derive(base, Font.BOLD, 10.5f);
        int h = 16, w = Math.max(h, g.getFontMetrics(f).stringWidth(s) + 8);
        g.setColor(AccountUi.BADGE);
        g.fillRoundRect(right - w, top, w, h, h, h);
        g.setColor(Color.WHITE);
        FunIcon.centerText(g, f, s, right - w / 2.0, top + h / 2.0);
    }

    /** Хрестик «закрити» кольором тексту. */
    static Icon cross(final int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = smooth(g0);
                g.setColor(LookTheme.palette().text2);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new java.awt.geom.Line2D.Double(x + 1, y + 1, x + size - 1, y + size - 1));
                g.draw(new java.awt.geom.Line2D.Double(x + size - 1, y + 1, x + 1, y + size - 1));
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /**
     * 25.12.2026 (гаммер: «Коли ти обрав в спільноті чи обговоренні щось, і вона відкрилась в другій половині шторки, дуже
     * бракує хрестика щоб закрити її та знову побачити весь список»): смужка з хрестиком над правою половиною. Вона стоїть
     * над прокруткою, тож хрестик видно завжди, хоч як далеко прогорнуто сторінку.
     */
    static JPanel closeBar(Runnable close) {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setBorder(new EmptyBorder(6, 12, 0, 10));
        bar.add(new Round(cross(11), 30, null, tr("community.closeTip"), null, close), BorderLayout.EAST);
        return bar;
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
        // 21.12.2026 (гаммер: «ми вчора фіксили шо повторне натискання на кнопку має закривати йобане випадаюче меню ...
        // а зараз повторне натискання закриває і миттєво відкриває його знову»): кнопки меню спільноти (дошка, сортування,
        // «...» тем, збірок і скрінів, гра паті, вкладення) не мали захисту, що є в смайликів і «Поділитись збіркою».
        // Тепер він тут, один на всі: меню кнопки відкрите чи щойно закрилось цим натисканням, і воно не відкривається знову
        if (!Emoji.again(menu, c)) place(menu, c, x, y);
    }

    /** Меню, що стає в тій самій кнопці після відповіді диска чи сервера: {@link Emoji#ask}. */
    static <T> void menuLater(final JComponent b, java.util.concurrent.Callable<T> job, final java.util.function.Consumer<T> show) {
        final Object key = Emoji.ask(b);
        if (key == null) return;
        CommunityDock.background(job, r -> {
            if (Emoji.ready(b, key)) show.accept(r);
        }, ex -> {
            if (Emoji.ready(b, key)) CommunityDock.toastError(ex);
        });
    }

    /** Лише місце: меню цілком у вікні. Повторний клік рахує той, хто кличе (дзвіночок смуги). */
    static void place(JPopupMenu menu, Component c, int x, int y) {
        Window w = SwingUtilities.getWindowAncestor(c);
        Dimension d = menu.getPreferredSize();
        if (w != null && w.isShowing() && c.isShowing()) {
            Point at = new Point(x, y);
            SwingUtilities.convertPointToScreen(at, c);
            Rectangle wr = w.getBounds();
            Insets in = w.getInsets();
            int right = wr.x + wr.width - in.right - 4, bottom = wr.y + wr.height - in.bottom - 4;
            int left = wr.x + in.left + 4, top = wr.y + in.top + 4;
            // 31.12.2026: внизу головного вікна смуга «Друзі та чат» (з 1.48.9), під неї меню не заходить
            bottom = Math.min(bottom, com.gummer.launcher.look.MorphRootPane.barTop(c) - 4);
            if (at.x + d.width > right) at.x = Math.max(left, right - d.width);
            // 22.12.2026: меню під кнопкою, якому не вистачає місця, не накриває її (другий клік влучав би в пункт меню,
            // а не в кнопку): стає над нею, а як і там тісно, то збоку
            Rectangle a = new Rectangle(c.getLocationOnScreen(), c.getSize());
            if (at.y >= a.y + a.height && at.y + d.height > bottom && a.height < 260) {
                if (a.y - 2 - d.height >= top) at.y = a.y - 2 - d.height;
                else if (a.x + a.width + 2 + d.width <= right) at.x = a.x + a.width + 2;
                else if (a.x - 2 - d.width >= left) at.x = a.x - 2 - d.width;
            }
            if (at.y + d.height > bottom) at.y = Math.max(top, bottom - d.height);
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
            JButton b = new JButton(Emoji.icon(CommunityDock.rxEmoji(k), 17)) {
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
            b.setPreferredSize(new Dimension(34, 26));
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

        /*
         * 22.12.2026 (гаммер: «Чому сторінка друга відкривається тільки коли клацну на аву, але не відкривається на
         * нік?»): напис з підказкою ловить мишу сам, і клік по ньому до рядка не доходив. Такі написи віддають мишу рядку;
         * кнопки і все, що слухає мишу для себе, не чіпаємо.
         */
        private final MouseAdapter pass = new MouseAdapter() {
            private void up(MouseEvent e) {
                Row.this.dispatchEvent(SwingUtilities.convertMouseEvent(e.getComponent(), e, Row.this));
            }

            @Override
            public void mousePressed(MouseEvent e) {
                up(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                up(e);
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                up(e);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                up(e);
            }
        };

        private void passMouse(Container c) {
            for (Component k : c.getComponents()) {
                if (k instanceof AbstractButton || k instanceof javax.swing.text.JTextComponent) continue;
                if (k instanceof JComponent && ((JComponent) k).getToolTipText() != null && k.getMouseListeners().length == 1) k.addMouseListener(pass); // єдиний слухач: підказка
                if (k instanceof Container) passMouse((Container) k);
            }
        }

        @Override
        public void doLayout() {
            super.doLayout();
            passMouse(this);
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
            com.gummer.launcher.look.RoundBg.paint(g, getWidth(), getHeight(), arc, bg, null, 0); // готові кути, не фігура на кожен кадр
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
        JComponent a = plain(who, 11.5f, true, whoColor);
        JComponent b = Emoji.has(what) ? Emoji.line(what, UIManager.getFont("Label.font").deriveFont(11.5f), whatColor) : plain(what, 11.5f, false, whatColor);
        // 23.12.2026: при 125% трикрапка виходила на кілька пікселів за край напису, і остання крапка зрізалась
        a.setBorder(new EmptyBorder(0, 0, 0, 8));
        if (b instanceof JLabel) b.setBorder(new EmptyBorder(0, 0, 0, 8));
        a.setMinimumSize(new Dimension(0, a.getPreferredSize().height));
        b.setMinimumSize(new Dimension(0, b.getPreferredSize().height));
        t.add(a);
        t.add(b);
        return t;
    }

    static JLabel plain(String s, float size, boolean bold, Color fg) {
        JLabel l = new JLabel() {
            @Override
            public FontMetrics getFontMetrics(Font f) {
                return Emoji.Wide.of(com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration()), getText());
            }
        };
        l.putClientProperty("html.disable", Boolean.TRUE); // нік і текст гравця: ніколи не розмітка
        l.setText(s);
        l.setFont(Fonts.derive(l.getFont(), bold ? Font.BOLD : Font.PLAIN, size));
        l.setForeground(fg);
        return l;
    }

    /** Текст повідомлення під перенос на ширину до {@code max}: ширина за найдовшим рядком, висота одразу правильна. */
    static JComponent text(String s, Font f, Color fg, int max) {
        JComponent c = BuildShare.body(s, f, fg);
        FontMetrics fm = c.getFontMetrics(f);
        int w = 0;
        boolean emoji = Emoji.has(s);
        for (String line : s.split("\n", -1)) w = Math.max(w, emoji ? Emoji.width(line, f, fm) + 6 : fm.stringWidth(line) + 3);
        if (c instanceof JTextPane) { // 23.12.2026: з посиланням чи емодзі літери ширші за FontMetrics, і остання зрізалась
            c.setSize(Short.MAX_VALUE, Short.MAX_VALUE);
            w = Math.max(w, c.getPreferredSize().width + 1);
        }
        if (w > max) BuildShare.slack(c);
        w = Math.max(14, Math.min(max, w));
        Dimension d = fixed(c, w).getPreferredSize();
        c.setMinimumSize(d); // у поля свій найменший розмір (~60 px), і бульбашка «ок» була втричі ширша за текст
        return c;
    }

    /** Порожній список: велика іконка і текст по центру (вужчий за {@link AccountUi#empty}). */
    static JPanel empty(FunIcon.Kind icon, String text) {
        JPanel p = new JPanel(Mig.of("insets 40 16 20 16, wrap 1, fillx, gap 0 10", "[grow,center]", ""));
        p.setOpaque(false);
        p.add(FunIcon.label(icon, 56));
        // 23.12.2026: рядки по центру під значком (поле з переносом тулило кілька рядків до лівого краю)
        JTextArea like = KidUi.text(text, 13.5f, true);
        JTextPane a = Emoji.view(text, like.getFont(), like.getForeground());
        javax.swing.text.SimpleAttributeSet mid = new javax.swing.text.SimpleAttributeSet();
        javax.swing.text.StyleConstants.setAlignment(mid, javax.swing.text.StyleConstants.ALIGN_CENTER);
        a.getStyledDocument().setParagraphAttributes(0, a.getDocument().getLength() + 1, mid, false);
        a.setFocusable(false);
        int w = Math.min(230, a.getFontMetrics(a.getFont()).stringWidth(text) + 12);
        a.setSize(w, Short.MAX_VALUE);
        // 23.12.2026: висота одразу стала: до першої розкладки поле рахувало її для ширини значка, і підказка стрибала
        p.add(a, "w " + w + "!, h " + a.getPreferredSize().height + "!");
        return p;
    }

    /** 18.12.2026 (гаммер: «поки список онлайн завантажується, додай "три крапочки"»): три крапки хвилею, поки чекаємо. */
    static final class Dots extends JPanel {
        private final Timer timer = new Timer(40, e -> {
            if (!com.gummer.launcher.look.Scrolling.elsewhere(this)) repaint();
        });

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
            draw(g0, getWidth(), getHeight());
        }

        /** Самі крапки посередині місця {@code w} на {@code h}: фаза за годинником, тож зміна малювальника не видна. */
        static void draw(Graphics g0, int w, int h) {
            Graphics2D g = smooth(g0);
            double t = LookTheme.LITE ? 0 : System.currentTimeMillis() % 1200 / 1200.0;
            for (int i = 0; i < 3; i++) {
                double k = LookTheme.LITE ? 0.5 : Math.max(0, Math.sin((t - i * 0.14) * 2 * Math.PI)); // 0..1, кожна трохи пізніше
                g.setColor(alpha(LookTheme.palette().text2, 90 + (int) (165 * k)));
                double d = 9, x = w / 2.0 + (i - 1) * 18 - d / 2, y = h / 2.0 - d / 2 - 6 * k;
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
        owner = GameOverlay.owner(owner); // поверх гри вікна спільноти належать оверлею, а не схованому лаунчеру
        final JDialog d = new com.gummer.launcher.look.SizedDialog(owner, title, modal ? Dialog.ModalityType.DOCUMENT_MODAL : Dialog.ModalityType.MODELESS);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.getRootPane().registerKeyboardAction(e -> {
            // 21.12.2026: Esc при відкритому меню закривав і меню, і все вікно разом з написаною темою
            if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) MenuSelectionManager.defaultManager().clearSelectedPath();
            else d.dispose();
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        if (!modal) single(d, title);
        return d;
    }

    /** Немодальне вікно лише одне за назвою: те саме вікно з іншим вмістом стає на місце попереднього. */
    static void single(final JDialog d, String title) {
        JDialog was = OPEN.put(title, d);
        if (was != null && was != d.getOwner()) was.dispose();
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                OPEN.values().remove(d);
            }
        });
    }

    /**
     * 29.12.2026 (гравець у TikTok: відкрите друге вікно зупиняло весь лаунчер): вікно, поруч з яким лаунчер працює далі
     * (чат, «Головна», гра). Відкрите з іншого вікна (скіни з вікна акаунта) не пускає кліки лише до того вікна, бо
     * результат повертається саме туди.
     */
    static JDialog beside(Window owner, String title) {
        final JDialog d = dialog(owner, title, false);
        if (d.getOwner() instanceof JDialog) cover((JDialog) d.getOwner(), d);
        return d;
    }

    private static void cover(final JDialog under, final JDialog d) {
        final JLayeredPane lp = under.getLayeredPane();
        final JComponent c = new JComponent() {
        };
        java.awt.event.MouseAdapter m = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                d.toFront();
            }
        };
        c.addMouseListener(m);
        c.addMouseMotionListener(m);
        c.addMouseWheelListener(m);
        final java.awt.event.ComponentAdapter fit = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                c.setBounds(0, 0, lp.getWidth(), lp.getHeight());
            }
        };
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                if (!d.isDisplayable()) return;
                c.setBounds(0, 0, lp.getWidth(), lp.getHeight());
                lp.add(c, Integer.valueOf(JLayeredPane.DRAG_LAYER + 50));
                lp.addComponentListener(fit);
            }

            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                lp.removeComponentListener(fit);
                lp.remove(c);
                lp.repaint();
            }
        });
    }

    /** Відкриті немодальні вікна за назвою. */
    private static final java.util.Map<String, JDialog> OPEN = new java.util.HashMap<String, JDialog>();

    /**
     * 22.12.2026 (гаммер: «скільки клацнув стільки створилось сторінок "запросити друга"»): вікно з такою назвою вже
     * відкрите: вивести його наперед, друге не створювати. false: його немає.
     */
    static boolean raise(String title) {
        JDialog d = OPEN.get(title);
        if (d == null || !d.isShowing()) return false;
        d.toFront();
        return true;
    }

    /**
     * 31.12.2026: вікно {@code d} відкрили в лаунчері, а тепер його просять з оверлея (або навпаки). Власника вікна змінити
     * не можна, тож поверх гри воно не з'явиться: його треба закрити і відкрити наново.
     */
    static boolean away(JDialog d, Window owner) {
        return over(d.getOwner()) != over(GameOverlay.owner(owner));
    }

    /** Вікно {@code w} відкрито поверх гри. */
    static boolean over(Window w) {
        for (; w != null; w = w.getOwner()) if (w == GameOverlay.window()) return true;
        return false;
    }

    /** Колонка вмісту шириною {@code w}. */
    static JPanel column(int w) {
        return new JPanel(Mig.of("insets 18 20 16 20, wrap 1, gap 0 10", "[" + w + "!,fill]", ""));
    }

    /** Заголовок вікна: іконка, назва, підпис (null: без). */
    static JPanel head(FunIcon.Kind icon, String title, String sub, int w) {
        JPanel h = new JPanel(Mig.of("insets 0, gap 12 2, fillx", "[][0:0:,grow,fill]", "[]0[]"));
        h.setOpaque(false);
        h.add(FunIcon.label(icon, 42), sub == null ? "" : "spany 2, aligny top");
        JLabel t = LookUi.title(title, 18f);
        if (t.getPreferredSize().width > w - 54) {
            // 23.12.2026: «Скарга на запис на стіні гравця ...» обрізався трьома крапками, тепер другий рядок
            JTextArea two = KidUi.text(title, 16f, false);
            two.setFont(t.getFont().deriveFont(16f));
            h.add(fixed(two, w - 54), "wrap, wmin 0, aligny center");
        } else {
            h.add(t, "wrap, wmin 0");
        }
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
        JPanel p = new JPanel(Mig.of("insets 4 0 0 0, gap 8 0, alignx right", "", ""));
        p.setOpaque(false);
        p.putClientProperty(BUTTONS, Boolean.TRUE);
        for (JButton b : bs) p.add(b, "h 34!");
        return p;
    }

    private static final String BUTTONS = "gc.dockButtons", CONTENT = "gc.dockContent";

    /**
     * 23.12.2026 (гравець з екраном 1280x720, «Нова тема»): вікно обрізалось до висоти екрана, а вміст ні, тож
     * «Опублікувати» лишалось за нижнім краєм. Коли і стиснутий список не рятує, вміст гортається, а кнопки завжди внизу.
     */
    private static void cap(JDialog d, GraphicsConfiguration gc) {
        if (gc == null) return;
        int most = LookUi.workHeight(d);
        if (d.getHeight() <= most) return;
        Object o = d.getRootPane().getClientProperty(CONTENT);
        if (o instanceof JPanel) {
            JPanel c = (JPanel) o;
            if (!(c.getParent() instanceof JViewport) && least(c) + d.getHeight() - c.getHeight() > most) {
                scrolled(c);
                d.pack();
            }
        }
        d.setSize(d.getWidth(), Math.min(d.getHeight(), most));
    }

    /** Найменша висота, за якої видно все, крім частини списків, що гортаються самі. */
    private static int least(JPanel c) {
        int h = c.getMinimumSize().height;
        for (Component k : c.getComponents()) {
            if (k.isVisible() && !hasScroll(k)) h += Math.max(0, k.getPreferredSize().height - k.getMinimumSize().height);
        }
        return h;
    }

    private static boolean hasScroll(Component c) {
        if (c instanceof JScrollPane) return true;
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) if (hasScroll(k)) return true;
        return false;
    }

    private static void scrolled(JPanel c) {
        Container up = c.getParent();
        JPanel foot = null;
        for (Component k : c.getComponents()) {
            if (k instanceof JPanel && Boolean.TRUE.equals(((JPanel) k).getClientProperty(BUTTONS))) foot = (JPanel) k;
        }
        JPanel all = new JPanel(new BorderLayout());
        all.setOpaque(false);
        up.remove(c);
        if (foot != null) {
            c.remove(foot);
            foot.setBorder(new EmptyBorder(6, 20, 14, 20));
            all.add(foot, BorderLayout.SOUTH);
        }
        final JScrollPane sp = new JScrollPane(c, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        all.add(sp, BorderLayout.CENTER);
        up.add(all, BorderLayout.CENTER);
        SwingUtilities.invokeLater(() -> sp.getViewport().setViewPosition(new Point(0, 0)));
    }

    /** 22.12.2026: вікно змінило висоту: підігнати і не дати йому вийти за край екрана. */
    static void refit(JDialog d) {
        if (!d.isShowing()) return;
        Rectangle was = d.getBounds();
        d.pack();
        GraphicsConfiguration gc = d.getGraphicsConfiguration();
        cap(d, gc);
        Rectangle s = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int top = s.y + in.top, max = s.y + s.height - in.bottom - d.getHeight();
        d.setLocation(was.x, Math.max(top, Math.min(was.y + (was.height - d.getHeight()) / 2, max)));
    }

    static void show(JDialog d, JPanel content, Window owner) {
        d.setContentPane(new JPanel(new BorderLayout())); // вміст завжди всередині: його може знадобитись гортати (cap)
        d.getContentPane().add(content, BorderLayout.CENTER);
        d.getRootPane().putClientProperty(CONTENT, content);
        content.setOpaque(false); // тло дає decorate
        LookUi.decorate(d, owner);
        d.pack();
        d.pack(); // 23.12.2026: висота рядка кнопок залежить від ширини, а її видно лише тепер (внизу лишалась порожня смуга)
        // 23.12.2026: великий масштаб Windows чи малий екран: вікно не вище екрана, список у ньому стає нижчим
        GraphicsConfiguration gc = owner != null ? owner.getGraphicsConfiguration() : d.getGraphicsConfiguration();
        cap(d, gc);
        d.setResizable(false);
        LookUi.center(d, owner);
        d.setVisible(true);
    }
}
