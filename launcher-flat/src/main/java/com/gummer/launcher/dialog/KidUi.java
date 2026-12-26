/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.text.View;
import java.awt.*;

/**
 * 28.11.2026: спільні шматки «дитячого» вигляду (власник: «переведи в подібний стиль як у грі з другом ... з
 * опитувальником»). Винесено з {@link FriendPlayDialog} без змін вигляду: заголовок з великою іконкою, смужка кроків,
 * великі картки вибору, рядки-галочки, кроки з цифрами. Ними ж зроблено «Імпорт з інших лаунчерів»
 * ({@link ImportOtherDialog}), «Набори модів» ({@link ModSetsPage}) і опитувальник нової збірки ({@link NewBuildQuiz}).
 */
final class KidUi {

    private KidUi() {
    }

    private static final String SIZED = "gc.sized";

    /**
     * Розмір під поточну сторінку. Тексти з переносом (JTextArea) знають свою висоту лише після першої розкладки на
     * потрібну ширину, тож перший pack дає зайве місце внизу; другий уже точний.
     */
    static void refit(JDialog d) {
        // 25.12.2026: вікно закрили, поки у фоні йшла робота, а pack() створював його наново, вже невидимим назавжди
        if (Boolean.TRUE.equals(d.getRootPane().getClientProperty(SIZED)) && !d.isDisplayable()) return;
        d.getRootPane().putClientProperty(SIZED, Boolean.TRUE);
        d.pack();
        d.validate();
        // 26.11.2026 (власник: «тут вікно занадто велике»): коли вікно вже показане, другий pack брав закешовані
        // розміри розкладки з першого (текст ще без ширини, тобто вищий): «Готово» мало 554 px замість 358. Нова
        // висота тексту кеш не скидає, тож скидаємо його самі для всього дерева.
        invalidateAll(d.getContentPane());
        d.pack();
        low(d);
        LookUi.center(d, d.getOwner());
    }

    /**
     * 24.12.2026 (тікет #620): вікно вище за екран (Full HD з масштабом 125-150% це 675-816 точок). Вміст гортається, а
     * нижній рядок з кнопками завжди на місці.
     */
    private static void low(JDialog d) {
        int most = LookUi.workHeight(d);
        if (d.getHeight() <= most) return;
        Container cp = d.getContentPane();
        if (cp instanceof com.gummer.launcher.look.Backdrop && cp.getComponentCount() == 1 && cp.getComponent(0) instanceof Container) cp = (Container) cp.getComponent(0);
        if (cp instanceof JPanel && !Boolean.TRUE.equals(((JPanel) cp).getClientProperty("gc.low")) && cp.getParent() != null) {
            final JPanel body = (JPanel) cp;
            Container up = body.getParent();
            JPanel all = new JPanel(new BorderLayout());
            all.putClientProperty("gc.low", Boolean.TRUE);
            all.setOpaque(body.isOpaque());
            all.setBackground(body.getBackground());
            JPanel foot = null;
            for (Component k : body.getComponents()) if (k.isVisible()) foot = k instanceof JPanel && buttonsOnly((JPanel) k) ? (JPanel) k : null;
            Insets in = body.getInsets();
            if (body.getLayout() instanceof MigLayout && in.left == 0) in = new Insets(0, 22, 18, 22); // поля колонки задає розкладка
            final JScrollPane sp = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUnitIncrement(24);
            all.add(sp, BorderLayout.CENTER);
            if (foot != null) {
                body.remove(foot);
                foot.setBorder(BorderFactory.createEmptyBorder(8, in.left, in.bottom, in.right));
                all.add(foot, BorderLayout.SOUTH);
            }
            if (d.getContentPane() == up || up instanceof com.gummer.launcher.look.Backdrop) up.add(all, BorderLayout.CENTER);
            else d.setContentPane(all);
            d.pack();
            SwingUtilities.invokeLater(() -> sp.getViewport().setViewPosition(new Point(0, 0)));
        }
        d.setSize(d.getWidth(), Math.min(d.getHeight(), most));
    }

    private static boolean buttonsOnly(JPanel p) {
        boolean any = false;
        for (Component k : p.getComponents()) {
            if (k instanceof JButton) any = true;
            else if (!(k instanceof JLabel) && k.isVisible() && !(k instanceof Box.Filler)) return false;
        }
        return any;
    }

    static void invalidateAll(Component c) {
        c.invalidate();
        if (c instanceof Container) for (Component ch : ((Container) c).getComponents()) invalidateAll(ch);
    }

    static final int W = 540;

    /** 16.12.2026 (гаммер: «зроби картки нижчими трохи ... шоб скролити було легше»): нижчі картки «Налаштувань збірки». */
    static final boolean LOW = false; // 16.12.2026 гаммер: «Поверни розмір карток як були»

    /**
     * 22.12.2026: слова гравця як є, з емодзі. {@link #text} вирізає з тексту емодзі і все, що схоже на теги: так роблять
     * для описів з Modrinth, а в дописах і коментарях від «Привіт 🇺🇦» залишалось «Привіт».
     */
    static JTextArea said(String s, float size, boolean dim) {
        JTextArea a = text("", size, dim);
        a.setText(s);
        return a;
    }

    /**
     * 23.12.2026: допис: посилання в ньому відкриваються (чужі сайти після попередження, {@link ChatLinks}), а рядки зі
     * смайлами тієї ж висоти, що і решта.
     */
    static javax.swing.text.JTextComponent words(String s, float size) {
        JTextArea a = said(s, size, false);
        if (!Emoji.has(a.getText()) && !ChatLinks.has(a.getText())) return a;
        JTextPane v = Emoji.view(a.getText(), a.getFont(), a.getForeground());
        v.setBorder(a.getBorder());
        ChatLinks.decorate(v);
        return v;
    }

    static JTextArea text(String s, float size, boolean dim) {
        JTextArea a = LookUi.body(s, dim);
        a.setFont(a.getFont().deriveFont(size));
        return a;
    }

    /**
     * 30.11.2026 (власник про «Поскаржитись»: «теж надто велике вікно»): текст для JOptionPane з точною шириною. Без
     * неї текст з переносом розкладався на ~100 px і давав вікно 342 px заввишки з одним словом у рядку.
     */
    static JTextArea dialogText(String s, int width) {
        JTextArea a = text(s, 13.5f, false);
        int w = com.formdev.flatlaf.util.UIScale.scale(width);
        a.setSize(w, Short.MAX_VALUE);
        a.setPreferredSize(new Dimension(w, a.getPreferredSize().height));
        return a;
    }

    /** Заголовок сторінки: велика іконка, назва і підзаголовок. */
    static JPanel header(FunIcon.Kind icon, String title, String sub) {
        JPanel h = new JPanel(Mig.of("insets 0, gap 14 2, fillx", "[][grow,fill]", "[]0[]"));
        h.setOpaque(false);
        h.add(FunIcon.label(icon, 52), "spany 2, aligny top");
        h.add(LookUi.title(title, 21f), "wrap");
        if (sub != null) h.add(text(sub, 13.5f, true), "w " + (W - 70) + "!, wmin 0");
        return h;
    }

    static JPanel column() {
        JPanel p = new JPanel(Mig.of("insets 20 22 18 22, wrap 1, gap 0 10, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        return p;
    }

    /** Смужка кроків «Як граємо, Ставлю мод, Заходимо в гру, Кличемо друга»: зроблені з галочкою, поточний кольором. */
    static final class Stepper extends JComponent {
        private final int current;
        private final String[] names;

        Stepper(String[] names, int current) {
            this.names = names;
            this.current = current;
            setPreferredSize(new Dimension(W, 54));
            setMinimumSize(new Dimension(W, 54));
            setFont(UIManager.getFont("Label.font").deriveFont(11.5f));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            LookTheme.Palette pal = LookTheme.palette();
            int n = names.length, d = 26, w = getWidth(), slot = w / n, cy = 15;
            for (int i = 0; i < n - 1; i++) {
                g.setColor(i < current ? new Color(0x2EB872) : pal.line);
                g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(slot * i + slot / 2 + d / 2 + 4, cy, slot * (i + 1) + slot / 2 - d / 2 - 4, cy);
            }
            for (int i = 0; i < n; i++) {
                int cx = slot * i + slot / 2;
                if (i < current) {
                    new FunIcon(FunIcon.Kind.CHECK, d).paintIcon(this, g, cx - d / 2, cy - d / 2);
                } else if (i == current) {
                    FunIcon.number(i + 1, d).paintIcon(this, g, cx - d / 2, cy - d / 2);
                } else {
                    com.gummer.launcher.look.Edge.pill(g, cx - d / 2, cy - d / 2, d, d, d, null, pal.line, 2.0);
                    g.setColor(pal.text3);
                    FunIcon.centerText(g, Fonts.derive(getFont(), Font.BOLD, 13f), String.valueOf(i + 1), cx, cy);
                }
                g.setFont(i == current ? Fonts.derive(getFont(), Font.BOLD) : getFont());
                g.setColor(i == current ? pal.text : pal.text3);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(names[i], cx - fm.stringWidth(names[i]) / 2, cy + d / 2 + 16);
            }
            g.dispose();
        }
    }

    /** Велика картка вибору: іконка, назва, підпис; підсвічується під мишею, натискається мишею, Enter і пробілом. */
    static JPanel choiceCard(FunIcon.Kind icon, String title, String sub, Runnable action) {
        // [0] миша над карткою, [1] фокус прийшов з клавіатури (перший автоматичний фокус вікна рамкою не малюється)
        final boolean[] hover = {false, false};
        final int[] focusCount = {0};
        final JPanel c = new JPanel(Mig.of("insets 16 14 16 14, wrap 1, gap 0 6, align center top", "[center]", "")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                LookTheme.Palette pal = LookTheme.palette();
                boolean on = hover[0] || (hover[1] && isFocusOwner());
                // фокус клавіатури лише рамкою: заливка на першій картці виглядала як уже зроблений вибір
                com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 24,
                        hover[0] ? blend(pal.surface, pal.accent, .16f) : pal.surface, on ? pal.accent : pal.line, on ? 2.5 : 1.5);
                g.dispose();
            }
        };
        c.setOpaque(false);
        c.setFocusable(true);
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.add(FunIcon.label(icon, 64));
        c.add(LookUi.title(title, 16f), "gaptop 4");
        CenterNote s = new CenterNote(sub, 220, 12.5f);
        c.add(s, "w 220!");
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                hover[0] = true;
                c.repaint();
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                hover[0] = false;
                c.repaint();
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                action.run();
            }
        });
        c.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(java.awt.event.KeyEvent e) {
                if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE) action.run();
            }
        });
        c.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                hover[1] = ++focusCount[0] > 1;
                c.repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                c.repaint();
            }
        });
        return c;
    }

    static Color blend(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** Рядок-перемикач: іконка, назва, підпис і галочка праворуч; клік будь-де по рядку перемикає. */
    static JPanel toggleRow(FunIcon.Kind icon, String title, String sub, String tip, final JCheckBox box) {
        JPanel r = LookUi.card("insets 8 12 8 10, gap 12 0, fillx", "[][grow,fill][]", "[]0[]");
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        r.add(FunIcon.label(icon, 32), "spany 2");
        r.add(LookUi.title(title, 13.5f));
        box.setOpaque(false);
        r.add(box, "spany 2, wrap");
        JLabel s = new JLabel(sub);
        s.setForeground(LookTheme.palette().text3);
        s.setFont(s.getFont().deriveFont(12f));
        r.add(s, "wmin 0");
        if (tip != null) {
            r.setToolTipText(tip);
            box.setToolTipText(tip);
        }
        r.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                box.doClick();
            }
        });
        return r;
    }

    /**
     * 16.12.2026 (гаммер: «дай можливість ЧЕРВОНИМ ПЕРЕМИКАЧЕМ ... шоб юзер знав, шо це небезпечно»): рядок з червоною
     * рамкою і червоним перемикачем. {@code width}: ширина тексту.
     */
    static JPanel dangerRow(String title, String sub, final JCheckBox box, int width) {
        final Color red = LookTheme.palette().danger;
        JPanel r = new JPanel(Mig.of("insets 10 14 10 14, gap 14 2, fillx", "[grow,fill][]", "[]0[]")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 20,
                        LookTheme.alpha(red, box.isSelected() ? 60 : 24), red, box.isSelected() ? 2.5 : 1.5);
                g.dispose();
            }
        };
        r.setOpaque(false);
        JLabel t = LookUi.title(title, 14f);
        t.setForeground(red);
        r.add(t, "wmin 0");
        box.setOpaque(false);
        box.setText(null);
        box.setIcon(new SwitchIcon(red));
        box.setSelectedIcon(box.getIcon());
        box.getAccessibleContext().setAccessibleName(title);
        r.add(box, "spany 2, aligny center, wrap");
        r.add(text(sub, 13f, false), "w " + width + "!, wmin 0");
        box.addItemListener(e -> r.repaint());
        java.awt.event.MouseAdapter click = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                box.doClick(0);
            }
        };
        r.addMouseListener(click);
        for (Component c : r.getComponents()) {
            if (c == box) continue;
            c.addMouseListener(click);
            c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return r;
    }

    /** 16.12.2026: вибір з двох плиток поруч, спершу вибрано першу. */
    static JPanel choice(Tile first, Tile second) {
        Tile.radio(java.util.Arrays.asList(first, second), 0);
        JPanel p = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[grow,fill,sg c][grow,fill,sg c]", "[fill]"));
        p.setOpaque(false);
        p.add(first, "wmin 0");
        p.add(second, "wmin 0");
        return p;
    }

    /** Перемикач: сірий, коли вимкнено, кольоровий, коли ввімкнено. */
    private static final class SwitchIcon implements Icon {
        private final Color on;

        SwitchIcon(Color on) {
            this.on = on;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            boolean sel = ((AbstractButton) c).isSelected();
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(sel ? on : new Color(0x5A5F69));
            g.fillRoundRect(x, y, 46, 26, 26, 26);
            g.setColor(Color.WHITE);
            g.fillOval(sel ? x + 23 : x + 3, y + 3, 20, 20);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 46;
        }

        @Override
        public int getIconHeight() {
            return 26;
        }
    }

    /** Крок у грі: кольорова цифра, іконка і одне-два речення. */
    static JPanel stepRow(int n, FunIcon.Kind icon, String s) {
        JPanel r = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][][grow,fill]", "[top]"));
        r.setOpaque(false);
        r.add(new JLabel(FunIcon.number(n, 28)));
        r.add(FunIcon.label(icon, 28));
        r.add(text(s, 14f, false), "w " + (W - 90) + "!, wmin 0, gaptop 4");
        return r;
    }

    /** Порада з іконкою (сторінка «Друг не бачить гру?» і нотатки під кроками). */
    static JPanel tipRow(FunIcon.Kind icon, String s) {
        JPanel r = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][grow,fill]", "[top]"));
        r.setOpaque(false);
        r.add(FunIcon.label(icon, 22));
        r.add(text(s, 13.5f, false), "w " + (W - 50) + "!, wmin 0, gaptop 2");
        return r;
    }

    static JButton iconButton(JButton b, FunIcon.Kind icon) {
        b.setIcon(new FunIcon(icon, 18));
        b.setIconTextGap(8);
        return b;
    }

    /**
     * 28.11.2026: плитка опитувальника: велика іконка, назва, один рядок підпису і (за бажанням) рядок стану знизу.
     * Два режими: вибір галочкою ({@link #selectable}, вибрана плитка з зеленою рамкою і галочкою в куті) або дія по кліку
     * (набори модів: відкрити набір). Миша, Enter і пробіл, як у {@link #choiceCard}.
     */
    /**
     * 06.12.2026 (гаммер: «відкриваєш налаштування - і тексти під Liquid Glass/Класика/Бібліотека пів секунди стоять в
     * одному місці, а за пів секунди "їдуть" трохи вище»). Підпис у два рядки по центру фіксованої ширини. Звичайний html
     * JLabel тут малювався двічі по-різному: розкладка вікна (MigLayout питає мінімальний і бажаний розмір) перемірювала
     * html-розмітку на всю ширину тексту в один рядок (166 px замість 126), і перше малювання брало висоту одного рядка
     * та ставило текст по центру мітки, на 8 px нижче. Саме малювання вже розкладало розмітку на справжню ширину, тож
     * будь-яке наступне перемальовування (наведення миші, курсор) ставило текст на місце. Тепер ширина розмітки
     * виставляється перед кожним розміром і кожним малюванням, і перший кадр такий самий, як решта.
     */
    static final class CenterNote extends JLabel {
        private final int w;

        CenterNote(String text, int width, float size) {
            super("<html><div style='text-align:center'>" + text + "</div></html>");
            this.w = width;
            setForeground(LookTheme.palette().text3);
            setFont(getFont().deriveFont(size));
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        private View fit(int width) {
            View v = (View) getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            if (v != null) {
                Insets in = getInsets();
                v.setSize(Math.max(1, width - in.left - in.right), 0);
            }
            return v;
        }

        @Override
        public Dimension getPreferredSize() {
            View v = fit(w);
            if (v == null) return super.getPreferredSize();
            Insets in = getInsets();
            return new Dimension(w, (int) Math.ceil(v.getPreferredSpan(View.Y_AXIS)) + in.top + in.bottom);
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
        protected void paintComponent(Graphics g) {
            fit(getWidth() > 0 ? getWidth() : w);
            super.paintComponent(g);
        }
    }

    static final class Tile extends JPanel {
        private boolean hover, keyFocus, selected, selectable;
        private int focusCount;
        private Runnable action;
        final JLabel status = com.gummer.launcher.look.Loading.autoDots(new JLabel()); // 14.12.2026: «Перевіряю...» плитки з крапками, що біжать
        private final java.util.List<Runnable> listeners = new java.util.ArrayList<Runnable>();

        Tile(FunIcon.Kind icon, String title, String sub, int width) {
            this(FunIcon.label(icon, 48), title, sub, width);
        }

        /** 28.11.2026: плитка з довільною картинкою замість іконки (мініатюра вигляду лаунчера, прапор мови). */
        Tile(JComponent picture, String title, String sub, int width) {
            super(Mig.of("insets 14 10 12 10, wrap 1, gap 0 4, align center top", "[center]", ""));
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            add(picture);
            add(LookUi.title(title, 15f), "gaptop 2");
            if (sub != null) {
                int lw = width - 24;
                add(new CenterNote(sub, lw, 12f), "w " + lw + "!");
            }
            status.setFont(Fonts.derive(status.getFont(), Font.BOLD, 12f));
            status.setHorizontalAlignment(SwingConstants.CENTER);
            status.setVisible(false);
            add(status, "hidemode 3, gaptop 2");
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (isEnabled()) press();
                }
            });
            addKeyListener(new java.awt.event.KeyAdapter() {
                @Override
                public void keyPressed(java.awt.event.KeyEvent e) {
                    if (isEnabled() && (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE)) press();
                }
            });
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    keyFocus = ++focusCount > 1;
                    repaint();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    repaint();
                }
            });
        }

        /** Нижча плитка для сторінок «Налаштувань збірки» ({@link #LOW}). */
        static Tile low(FunIcon.Kind icon, String title, String sub, int width) {
            return LOW ? small(icon, title, sub, width) : new Tile(icon, title, sub, width);
        }

        /** Завжди нижча: вибір з двох плиток у вікнах ({@link #choice}). */
        static Tile small(FunIcon.Kind icon, String title, String sub, int width) {
            return squeeze(new Tile(FunIcon.label(icon, 36), title, sub, width));
        }

        private static Tile squeeze(Tile t) {
            Mig.layout((MigLayout) t.getLayout(), "insets 8 10 7 10, wrap 1, gap 0 1, align center top");
            return t;
        }

        static Tile low(JComponent picture, String title, String sub, int width) {
            Tile t = new Tile(picture, title, sub, width);
            return LOW ? squeeze(t) : t;
        }

        /** Плитка-галочка: клік вибирає і знімає вибір. */
        Tile selectable(boolean on) {
            selectable = true;
            selected = on;
            return this;
        }

        private java.util.List<Tile> group;

        /**
         * 28.11.2026: одна з кількох (як перемикач): клік вибирає цю і знімає вибір з решти групи, повторний клік
         * вибору не знімає, а ще раз кличе слухачів. Слухачі {@link #onChange} спрацьовують лише на плитці, яку вибрали.
         */
        static void radio(java.util.List<Tile> tiles, int selectedIndex) {
            for (int i = 0; i < tiles.size(); i++) {
                Tile t = tiles.get(i);
                t.selectable = true;
                t.selected = i == selectedIndex;
                t.group = tiles;
            }
        }

        Tile onClick(Runnable r) {
            action = r;
            return this;
        }

        /** Слухач зміни вибору. */
        Tile onChange(Runnable r) {
            listeners.add(r);
            return this;
        }

        boolean isSelected() {
            return selected;
        }

        void setSelected(boolean on) {
            if (selected == on) return;
            selected = on;
            repaint();
            for (Runnable r : listeners) r.run();
        }

        /** Рядок стану під підписом (null: сховати); green: зеленим, інакше сірим. */
        void setStatus(String text, boolean green) {
            // 06.12.2026 (гаммер: «кнопки бігають від догрузки даних»): напис під плиткою («Радимо для твого ПК», «✓ Готово
            // до гри») з'являвся пізніше і робив плитку вищою, тож усе нижче з'їжджало. Щойно плитка має стан, місце під
            // напис лишається завжди, без напису там пробіл
            status.setText(text == null || text.isEmpty() ? " " : text);
            status.setForeground(green ? new Color(0x2EB872) : LookTheme.palette().text3);
            status.setVisible(true);
            revalidate();
            repaint();
        }

        private void press() {
            if (group != null) {
                if (!selected) {
                    for (Tile t : group) {
                        if (t != this && t.selected) {
                            t.selected = false;
                            t.repaint();
                        }
                    }
                    setSelected(true);
                } else {
                    for (Runnable r : listeners) r.run(); // ще раз ту саму (пресет ФПС: застосувати знову)
                }
            } else if (selectable) setSelected(!selected);
            if (action != null) action.run();
        }

        @Override
        public void setEnabled(boolean on) {
            super.setEnabled(on);
            setCursor(Cursor.getPredefinedCursor(on ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            LookTheme.Palette pal = LookTheme.palette();
            boolean on = isEnabled() && (hover || (keyFocus && isFocusOwner()));
            Color fill = selected ? blend(pal.surface, pal.accent, hover ? .24f : .16f) : hover && isEnabled() ? blend(pal.surface, pal.accent, .1f) : pal.surface;
            com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 24, fill,
                    selected || on ? pal.accent : pal.line, selected ? 2.5 : on ? 2 : 1.5);
            g.dispose();
        }

        @Override
        protected void paintChildren(Graphics g) {
            if (!isEnabled() && g instanceof Graphics2D) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .45f));
                super.paintChildren(g2);
                g2.dispose();
            } else {
                super.paintChildren(g);
            }
            paintCheck(g);
        }

        /**
         * 30.11.2026 (власник: «галочки за картками»): галочка і кружечок поверх картинки плитки. Раніше вони малювались
         * у {@code paintComponent}, а широка мініатюра вигляду в «Налаштуваннях» лягала зверху і ховала їх.
         */
        private void paintCheck(Graphics g0) {
            if (!selectable) return;
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = 22, x = getWidth() - d - 10, y = 10;
            if (selected) {
                new FunIcon(FunIcon.Kind.CHECK, d).paintIcon(this, g, x, y);
            } else {
                com.gummer.launcher.look.Edge.pill(g, x, y, d, d, d, null, LookTheme.palette().line, 2.0);
            }
            g.dispose();
        }
    }
}
